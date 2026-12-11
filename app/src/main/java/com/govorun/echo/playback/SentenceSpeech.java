package com.govorun.echo.playback;

import java.text.BreakIterator;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

public final class SentenceSpeech {
 private static final java.util.regex.Pattern ADDRESS=java.util.regex.Pattern.compile(
  "(?iu)(?:^|(?<!\\p{L})(?:в|из|до|около|по|под|при)\\h+)г\\.\\h*$|(?<![\\p{L}\\p{N}])(?:ул|пер|просп|наб)\\.\\h*$");
 private static final java.util.regex.Pattern TWO_INITIALS=java.util.regex.Pattern.compile(
  "(?<![\\p{L}\\p{N}])(?:[А-ЯЁA-Z]\\.\\h*){2,3}$");
 private static final java.util.regex.Pattern ONE_INITIAL=java.util.regex.Pattern.compile(
  "(?<![\\p{L}\\p{N}])[А-ЯЁA-Z]\\.\\h*$");
 private static final java.util.regex.Pattern INITIAL_NEXT=java.util.regex.Pattern.compile(
  "^[А-ЯЁA-Z]\\.\\h*[А-ЯЁA-Z]");
 private static boolean continuesSentence(String source,int floor,int boundary){
  int next=boundary;
  while(next<source.length() && Character.isWhitespace(source.charAt(next)))next++;
  if(next>=source.length() || !Character.isUpperCase(source.codePointAt(next)))return false;
  String left=source.substring(Math.max(floor,boundary-48),boundary);
  if(ADDRESS.matcher(left).find() || TWO_INITIALS.matcher(left).find())return true;
  return ONE_INITIAL.matcher(left).find() &&
    INITIAL_NEXT.matcher(source.substring(next,Math.min(source.length(),next+12))).find();
 }
 private static boolean separator(char c){
  return Character.isWhitespace(c) || c=='.' || c=='!' || c=='?' || c=='…';
 }
 public static List<String> from(String source,int tapped,int max) {
  if(source==null||source.isBlank()||max<2)return List.of();
  int at=Math.max(0,Math.min(source.length()-1,tapped));
  while(at<source.length()&&Character.isWhitespace(source.charAt(at)))at++;
  if(at==source.length())return List.of();
  BreakIterator sentences=BreakIterator.getSentenceInstance(Locale.forLanguageTag("ru"));
  sentences.setText(source);
  int start=sentences.isBoundary(at)?at:sentences.preceding(at);
  int line=source.lastIndexOf('\n',at-1);
  final int floor=line+1;
  start=Math.max(floor,Math.max(0,start));
  // Older BreakIterator implementations treat Russian address abbreviations or initials
  // before a capital as sentence ends; sometimes a delimiter itself is returned.
  while(start>floor && continuesSentence(source,floor,start)){
    int previous=sentences.preceding(start);
    start=Math.max(floor,previous);
  }
  while(start<at && separator(source.charAt(start)))start++;
  ArrayList<String> result=new ArrayList<>();
  int begin=start;
  while(begin<source.length()) {
    int end=Math.min(source.length(),begin+max);
    if(end<source.length()) {
      int space=end;
      while(space>begin&&!Character.isWhitespace(source.charAt(space)))space--;
      if(space>begin)end=space;
      else if(Character.isLowSurrogate(source.charAt(end)))end--;
    }
    String block=source.substring(begin,end).strip();
    if(!block.isEmpty())result.add(block);
    begin=end;
    while(begin<source.length()&&Character.isWhitespace(source.charAt(begin)))begin++;
  }
  return List.copyOf(result);
 }
}
