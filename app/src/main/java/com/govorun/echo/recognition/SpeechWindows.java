package com.govorun.echo.recognition;

final class SpeechWindows {
 static int sample(byte[] bytes,int i) {
  int j=i*2;
  return (short)((bytes[j]&255)|(bytes[j+1]<<8));
 }
 // Prefer a quiet boundary near the end of the window. Always consume every sample once.
 static int cut(byte[] bytes,int samples,int lookback) {
  if(samples<320||lookback<320)return samples;
  int quiet=samples,best=Integer.MAX_VALUE;
  int start=Math.max(160,samples-lookback);
  for(int mid=start;mid<=samples-160;mid+=160){
   int sum=0;
   for(int i=mid-160;i<mid+160;i+=4)sum+=Math.abs(sample(bytes,i));
   if(sum<=best){best=sum;quiet=mid;}
  }
  // No actual quiet region: keep the widest window rather than chopping on any loud boundary.
  return best<=250*80?quiet:samples;
 }
}
