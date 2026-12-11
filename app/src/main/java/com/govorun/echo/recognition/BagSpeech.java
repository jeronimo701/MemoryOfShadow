// SPDX-License-Identifier: GPL-3.0-only
package com.govorun.echo.recognition;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import com.k2fsa.sherpa.onnx.*;
import java.io.*;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Exact, same-signature read-only EvaBag contract; no network and no persistent copy of shared models. */
final class BagSpeech {
 private static final String PACKAGE="ru.nanospora.evabag";
 private static final String AUTHORITY=PACKAGE+".models";
 static final String PERMISSION=PACKAGE+".permission.READ_MODELS";
 private static final Uri ROOT=Uri.parse("content://"+AUTHORITY);
 enum Speech {
  GIGA4("gigaam-v4-ru-en","GigaAM v4 · русский и английский",64,
      new String[]{"model.int8.onnx","tokens.txt"},240292346L,841L),
  GIGA3("gigaam-v3","GigaAM v3",64,
      new String[]{"model.int8.onnx","tokens.txt"},224721476L,196L),
  PUNCT("gigaam-v3-punct","GigaAM v3 · с пунктуацией",64,
      new String[]{"encoder.int8.onnx","decoder.onnx","joiner.onnx","tokens.txt"},224570820L,4600132L,2712896L,13354L),
  WHISPER("whisper-tiny","Whisper Tiny",80,
      new String[]{"tiny-encoder.int8.onnx","tiny-decoder.int8.onnx","tiny-tokens.txt"},12937772L,89855401L,816730L);
  final String id,label;
  final int features;
  final String[] names;
  final long[] lengths;
  Speech(String id,String label,int features,String[] names,long... lengths){
   this.id=id;this.label=label;this.features=features;this.names=names;this.lengths=lengths;
  }
  Uri uri(int i){return ROOT.buildUpon().appendPath("v1").appendPath(id).appendPath(names[i]).build();}
 }

 static boolean installed(Context c){
  try{
   var pm=c.getPackageManager();
   var p=pm.resolveContentProvider(AUTHORITY,0);
   return p!=null&&PACKAGE.equals(p.packageName)&&AUTHORITY.equals(p.authority)
       &&p.enabled&&p.exported&&PERMISSION.equals(p.readPermission)
       &&pm.checkSignatures(c.getPackageName(),PACKAGE)==PackageManager.SIGNATURE_MATCH
       &&c.checkSelfPermission(PERMISSION)==PackageManager.PERMISSION_GRANTED;
  } catch(RuntimeException e){return false;}
 }
 static boolean openBag(Context c){
  if(!installed(c))return false;
  try {
   Intent i=c.getPackageManager().getLaunchIntentForPackage(PACKAGE);
   if(i==null)return false;
   c.startActivity(i);return true;
  }catch(RuntimeException e){return false;}
 }
 static List<Speech> ready(Context c){
  if(!installed(c))return List.of();
  try{
   Bundle b=c.getContentResolver().call(ROOT,"list_ready_speech_v1",null,null);
   var ids=b==null?null:b.getStringArrayList("ready_ids");
   var out=new ArrayList<Speech>();
   if(ids!=null)for(var s:Speech.values())if(ids.contains(s.id))out.add(s);
   return out;
  }catch(RuntimeException e){return List.of();}
 }
 static List<Choice> choices(Context c){
  var out=new ArrayList<Choice>();
  var shared=ready(c);
  for(var s:shared)out.add(new Choice(s,true));
  for(var s:Speech.values())if(LocalSpeechStore.ready(c,s))out.add(new Choice(s,false));
  return out;
 }
 static String localVersion(Context c){
  var options=choices(c);
  return options.isEmpty()?null:options.get(0).speech().label;
 }
 record Choice(Speech speech, boolean bag) {}
 static OfflineRecognizer open(Context c,Choice choice,Runnable ensureActive)throws IOException{
  var speech=choice.speech();
  var staged=new ArrayList<ParcelFileDescriptor>();
  try{
   var paths=new ArrayList<String>();
   if(choice.bag()){
    long needed=32_000_000L;
    for(long n:speech.lengths)needed+=n;
    if(c.getCacheDir().getUsableSpace()<needed)throw new IOException("No scratch space");
    for(int i=0;i<speech.names.length;i++){
     ensureActive.run();
     staged.add(stage(c,speech.uri(i),speech.lengths[i],ensureActive));
    }
    for(var fd:staged)paths.add("/proc/self/fd/"+fd.getFd());
   }else{
    if(!LocalSpeechStore.ready(c,speech))throw new FileNotFoundException("Local model missing");
    for(var name:speech.names)paths.add(new File(LocalSpeechStore.dir(c,speech),name).getAbsolutePath());
   }
   var m=new OfflineModelConfig();
   switch(speech){
    case GIGA4,GIGA3 -> {m.getNemo().setModel(paths.get(0));m.setModelType("nemo_ctc");}
    case PUNCT -> {
     var t=m.getTransducer();t.setEncoder(paths.get(0));t.setDecoder(paths.get(1));t.setJoiner(paths.get(2));
     m.setModelType("nemo_transducer");
    }
    case WHISPER -> {
     var w=m.getWhisper();w.setEncoder(paths.get(0));w.setDecoder(paths.get(1));
     w.setLanguage("ru");w.setTask("transcribe");m.setModelType("whisper");
    }
   }
   m.setTokens(paths.get(paths.size()-1));m.setProvider("cpu");m.setNumThreads(2);
   var cfg=new OfflineRecognizerConfig();cfg.setModelConfig(m);
   cfg.setFeatConfig(new FeatureConfig(16000,speech.features,0f));cfg.setDecodingMethod("greedy_search");
   ensureActive.run();
   return new OfflineRecognizer(null,cfg);
  }finally{for(var fd:staged)try{fd.close();}catch(IOException ignored){}}
 }
 // Native Sherpa needs to reopen paths. The private scratch inode is unlinked immediately,
 // owned by this process, and only alive until native initialization closes the descriptors.
 private static ParcelFileDescriptor stage(Context c,Uri uri,long size,Runnable ensureActive)throws IOException{
  File tmp=File.createTempFile("notebook-asr-", ".part", c.getCacheDir());
  try{
   ParcelFileDescriptor fd=ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_WRITE);
   boolean accepted=false;
   try{
    Files.delete(tmp.toPath());
    try(var input=c.getContentResolver().openInputStream(uri);
        var out=new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fd.getFileDescriptor()))){
     if(input==null)throw new FileNotFoundException("Shared model missing");
     byte[] buf=new byte[128*1024]; long count=0;
     for(int n;(n=input.read(buf))!=-1;){
      ensureActive.run();
      if(n==0)continue;
      count+=n;
      if(count>size)throw new IOException("Incorrect model length");
      out.write(buf,0,n);
     }
     if(count!=size)throw new IOException("Incorrect model length");
    }
    accepted=true;return fd;
   }finally{if(!accepted)fd.close();}
  }finally{Files.deleteIfExists(tmp.toPath());}
 }
}
