package com.govorun.echo.recognition;

import android.app.Activity;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Model setup stays usable without Bag, a Fairy install, or network access inside Notebook. */
public final class SpeechSetupActivity extends Activity {
 private static final int PICK_ARCHIVE=340;
 private static final String BAG_RELEASE_APK="https://github.com/jeronimo701/EvaBag/releases/download/v0.1.0/EvaBag-0.1.0.apk";
 private final AtomicBoolean cancelled=new AtomicBoolean();
 private BagSpeech.Speech pending;
 private LinearLayout body;
 private TextView status;
 private boolean busy,closed,showShared;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 @Override protected void onCreate(Bundle b){
  super.onCreate(b);
  showShared=b!=null&&b.getBoolean("show_shared");
  if(b!=null)try{pending=BagSpeech.Speech.valueOf(b.getString("archive_for",""));}catch(IllegalArgumentException ignored){}
  body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(20),dp(20),dp(20),dp(24));
  ScrollView scroll=new ScrollView(this);scroll.addView(body);
  setContentView(scroll);
 }
 @Override protected void onResume(){super.onResume();if(!busy)render();}
 @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);if(pending!=null)b.putString("archive_for",pending.name());b.putBoolean("show_shared",showShared);}
 @Override protected void onDestroy(){closed=true;cancelled.set(true);super.onDestroy();}
 private void label(String text,int size){
  var row=new TextView(this);row.setText(text);row.setTextSize(size);row.setPadding(0,dp(6),0,dp(10));body.addView(row);
 }
 private void button(String text,Runnable click){
  var row=new Button(this);row.setText(text);row.setAllCaps(false);
  row.setOnClickListener(v->click.run());body.addView(row);
 }
 private void render(){
  render(List.of());
  if(BagSpeech.installed(this))new Thread(()->{
   var ready=BagSpeech.ready(this);
   runOnUiThread(()->{if(!closed&&!busy)render(ready);});
  },"NotebookSpeechCatalog").start();
 }
 private void render(List<BagSpeech.Speech> ready){
  body.removeAllViews();label("Офлайн-модели речи",24);
  boolean bag=BagSpeech.installed(this);
  if(bag){
   label("Основной источник · Мешочек Евы",17);
   label(ready.isEmpty()?"Готовые модели появятся здесь после загрузки в Мешочке."
       :"Память Евы использует готовые модели из Мешочка без повторной загрузки.",14);
   button("Открыть Мешочек Евы",()->{
    if(!BagSpeech.openBag(this))Toast.makeText(this,"Мешочек не удалось открыть",Toast.LENGTH_SHORT).show();
   });
  }
  label(bag?"Запасной источник · модели в Памяти Евы":"Скачать или установить модель в Память Евы",17);
  label("После установки модель расшифровывает обычные записи и импортированное аудио без интернета.",14);
  for(var model:BagSpeech.Speech.values()){
   var p=LocalSpeechStore.pack(model);
   var installed=LocalSpeechStore.ready(this,model);
   String badges=(ready.contains(model)?" ✓ в Мешочке":"")+(installed?" ✓ в Памяти Евы":"");
   label(model.label+badges,17);
   if(!ready.contains(model)&&!installed){
    label("Архив: "+(p.bytes()/1_000_000)+" МБ. Скачай его, затем выбери ниже «Установить из файла».",13);
    button("Скачать архив "+model.label,()->openDownload(p.url().toString()));
    button("Установить из файла",()->pick(model));
   }
  }
  if(!bag){
   button(showShared?"Скрыть общий источник":"Дополнительно · общий источник моделей",()->{
    showShared=!showShared;
    render(ready);
   });
   if(showShared){
    label("Мешочек позволяет использовать одну копию модели в нескольких приложениях. Для работы Памяти Евы он не обязателен.",14);
    button("Скачать Мешочек Евы",()->openDownload(BAG_RELEASE_APK));
   }
  }
  status=new TextView(this);body.addView(status);
 }
 private void openDownload(String url){
  try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
  catch(ActivityNotFoundException|SecurityException e){Toast.makeText(this,"Нет приложения для скачивания",Toast.LENGTH_SHORT).show();}
 }
 @SuppressWarnings("deprecation")
 private void pick(BagSpeech.Speech model){
  if(busy)return;
  pending=model;
  try{
   startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
       .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),PICK_ARCHIVE);
  }catch(ActivityNotFoundException|SecurityException e){pending=null;status.setText("Нет приложения для выбора файла");}
 }
 @Override @SuppressWarnings("deprecation") protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request!=PICK_ARCHIVE)return;
  var model=pending;pending=null;
  if(busy||model==null||result!=RESULT_OK||data==null||data.getData()==null)return;
  var uri=data.getData();busy=true;cancelled.set(false);
  body.removeAllViews();label("Устанавливаю "+model.label,21);
  status=new TextView(this);status.setText("Проверяю архив…");body.addView(status);
  button("Отменить",()->cancelled.set(true));
  new Thread(()->{
   String message;
   try{
    LocalSpeechStore.install(getApplicationContext(),model,uri,cancelled::get,
        percent->runOnUiThread(()->{if(!closed)status.setText("Импорт: "+percent+" %");}));
    message="Модель установлена. Выбери «Автоматически» в настройках распознавания.";
   }catch(java.util.concurrent.CancellationException e){
    message="Импорт отменён";
   }catch(java.io.IOException|RuntimeException e){
    message="Не удалось установить модель. Проверь, что выбран официальный полный архив и хватает места.";
   }
   final String show=message;
   runOnUiThread(()->{if(!closed){busy=false;render();Toast.makeText(this,show,Toast.LENGTH_LONG).show();}});
  },"NotebookSpeechImport").start();
 }
}
