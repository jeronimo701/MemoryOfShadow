// SPDX-License-Identifier: GPL-3.0-only
package com.govorun.echo.recognition;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.*;
import org.apache.commons.compress.archivers.tar.*;
import org.apache.commons.compress.compressors.bzip2.*;

/** Imports only published, pinned model archives from the user's Files picker. */
final class LocalSpeechStore {
 record Part(String name,long length,String sha) {}
 record Pack(String id,String label,String summary,URI url,long bytes,String sha,List<Part> parts) {
  long installedBytes(){return parts.stream().mapToLong(Part::length).sum();}
 }
 private static Pack speech(String id,String label,String summary,String url,long bytes,String sha,String[] names,long[] sizes,String[] hashes){
  var parts=new ArrayList<Part>();
  for(int i=0;i<names.length;i++)parts.add(new Part(names[i],sizes[i],hashes[i]));
  return new Pack(id,label,summary,URI.create(url),bytes,sha,List.copyOf(parts));
 }
 static final List<Pack> PACKS=List.of(
  speech("gigaam-v4-ru-en","GigaAM v4 · русский и английский","Рекомендую для Лапок: диктовка на русском и английском с пунктуацией","https://github.com/AndyShaman/BYDMate/releases/download/asr-gigaam-v4/sherpa-onnx-nemo-ctc-gigaam-v4-ru-en-int8.tar.bz2",160261337L,"6191bd6a3f666b4cdeb449d7629b08875de0aaf40afd512426fc27a31b3d064e",new String[]{"model.int8.onnx","tokens.txt"},new long[]{240292346L,841L},new String[]{"17667dcd9f5244a6b58fed7c15882e287ae883b609a03b6b6c2485e7e45560ac","4d2eff5a043cc91a9b42a58640acffd9081465067c300250dd261828b0cb6e86"}),
  speech("gigaam-v3","GigaAM v3","Русские команды и простой текст; не расставляет знаки препинания","https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-ctc-giga-am-v3-russian-2025-12-16.tar.bz2",163286197L,"e1291d704460cab4a01716081170c86c12f6b15338a1534f71cc5956922adb52",new String[]{"model.int8.onnx","tokens.txt"},new long[]{224721476L,196L},new String[]{"f86ebfa0429ced91be6054fc344827e9c6c2572f3c318416cd974b06f66437ec","17cc514451bcceac9c280068c71502f8448f99e9fb1456b8d0761651fd0392f2"}),
  speech("whisper-tiny","Whisper Tiny","Компактный вариант для коротких фраз, когда важен размер модели","https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2",116204861L,"c46116994e539aa165266d96b325252728429c12535eb9d8b6a2b10f129e66b1",new String[]{"tiny-encoder.int8.onnx","tiny-decoder.int8.onnx","tiny-tokens.txt"},new long[]{12937772L,89855401L,816730L},new String[]{"d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434","d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925","b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"}),
  speech("gigaam-v3-punct","GigaAM v3 · с пунктуацией","Русская диктовка с заглавными буквами и знаками препинания","https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-transducer-punct-giga-am-v3-russian-2025-12-16.tar.bz2",170197019L,"f9620a0099019c6afcee26525ef9ed3297fa50dd5691c1902af0c948fc1a470b",new String[]{"encoder.int8.onnx","decoder.onnx","joiner.onnx","tokens.txt"},new long[]{224570820L,4600132L,2712896L,13354L},new String[]{"369f35a71bf288d3b8e0391fabd8dba5f2314088d440bca474056b7b4b6e66bf","38fc7475443ea2a26f63211ca350f73ac50fff824ab7a3876ee2bd610c53bbc4","602ff7017a93311aad34df1437c8d7f49911353c13d6eae7a6ee7b041339465c","39abae20e692998290c574e606f11a9edef2902a1995463fcff63d1490cf22b7"})
 );
 static Pack pack(BagSpeech.Speech s){return PACKS.stream().filter(p->p.id().equals(s.id)).findFirst().orElseThrow();}
 static File dir(Context c,BagSpeech.Speech s){return new File(c.getNoBackupFilesDir(),"notebook-speech-v1/"+s.id+"-"+pack(s).sha().substring(0,12));}
 static boolean ready(Context c,BagSpeech.Speech s){
  for(var p:pack(s).parts()){
   File f=new File(dir(c,s),p.name());
   if(!f.isFile()||f.length()!=p.length())return false;
  }
  return true;
 }
 static synchronized void install(Context c,BagSpeech.Speech s,Uri uri,BooleanSupplier stop,IntConsumer progress)throws IOException{
  if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("Invalid document");
  if(ready(c,s))return;
  var p=pack(s);File finalDir=dir(c,s);File root=finalDir.getParentFile();
  if(root==null||(!root.isDirectory()&&!root.mkdirs()))throw new IOException("No model storage");
  if(root.getUsableSpace()<p.bytes()+p.installedBytes()+32_000_000L)throw new IOException("Not enough room");
  Path stage=Files.createTempDirectory(root.toPath(),".staging-");
  File archive=stage.resolve("archive.part").toFile();
  try{
   try(var input=c.getContentResolver().openInputStream(uri)){
    if(input==null)throw new FileNotFoundException("Archive missing");
    copyVerified(input,archive,p.bytes(),p.sha(),stop,v->progress.accept(v*9/10),true);
   }
   unpack(archive,stage,p,stop);Files.delete(archive.toPath());
   cancel(stop);
   // Move fresh verified directory as one unit; never overwrite or erase an installed model.
   if(!ready(c,s))Files.move(stage,finalDir.toPath(),StandardCopyOption.ATOMIC_MOVE);
   progress.accept(100);
  }finally{
   Files.deleteIfExists(archive.toPath());
   for(var part:p.parts())Files.deleteIfExists(stage.resolve(part.name()));
   Files.deleteIfExists(stage);
  }
 }
 private static void cancel(BooleanSupplier stop){if(stop.getAsBoolean())throw new CancellationException();}
 static void unpack(File archive,Path stage,Pack p,BooleanSupplier stop)throws IOException{
  var parts=new HashMap<String,Part>(); for(var n:p.parts())parts.put(n.name(),n);
  try(var stream=new TarArchiveInputStream(new BZip2CompressorInputStream(new BufferedInputStream(new FileInputStream(archive))))){
   for(TarArchiveEntry entry;(entry=stream.getNextEntry())!=null;){
    cancel(stop);
    String name=entry.getName();
    if(name.startsWith("/")||name.contains("\\")||name.contains(":")||Arrays.asList(name.split("/")).contains(".."))
     throw new IOException("Invalid archive entry");
    int slash=name.lastIndexOf('/'); String base=name.substring(slash+1);
    var part=parts.get(base);if(part==null)continue;
    if(!entry.isFile()||entry.isSymbolicLink()||entry.isLink()||entry.getSize()!=part.length())
     throw new IOException("Повреждён компонент модели");
    copyVerified(stream,stage.resolve(part.name()).toFile(),part.length(),part.sha(),stop,v->{},false);
    parts.remove(base);
    if(parts.isEmpty())break;
   }
  }
  if(!parts.isEmpty())throw new IOException("В архиве нет всех компонентов");
 }
 static void copyVerified(InputStream in,File out,long expected,String sha,BooleanSupplier stop,IntConsumer percent,boolean strictEnd)throws IOException{
  MessageDigest md;
  try{md=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
  long total=0; int last=-1;
  try(var sink=new FileOutputStream(out)){
   byte[] block=new byte[128*1024];
   while(total<expected){
    cancel(stop); int n=in.read(block,0,(int)Math.min(block.length,expected-total)); if(n<0)break;if(n==0)continue;
    total+=n;md.update(block,0,n);sink.write(block,0,n);
    int q=(int)(total*100/expected);if(q!=last){last=q;percent.accept(q);}
   }
   if(total!=expected||(strictEnd&&in.read()!=-1)||!sha.equals(hex(md.digest())))
    throw new IOException("Не совпал размер или SHA-256");
   sink.getFD().sync();
  }
 }
 private static String hex(byte[] data){
  char[] hex="0123456789abcdef".toCharArray();StringBuilder s=new StringBuilder(data.length*2);
  for(byte b:data){s.append(hex[(b&255)>>4]).append(hex[b&15]);}return s.toString();
 }
}
