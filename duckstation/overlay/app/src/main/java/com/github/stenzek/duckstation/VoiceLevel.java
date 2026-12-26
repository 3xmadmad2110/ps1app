package com.github.stenzek.duckstation;

// One processor per capture session. Gate before amplification so the gain
// cannot open its own gate. Smooth gain recovery after loud syllables.
final class VoiceLevel {
    private double gain=2.0;
    private int tail;
    boolean process(short[] pcm,int level){
        if(level<=0){tail=0;return false;}
        long sum=0;
        for(short v:pcm)sum+=(long)v*v;
        double rms=Math.sqrt((double)sum/pcm.length);
        if(rms>=65 || (tail>0 && rms>=48))tail=9;
        if(tail==0)return false;
        tail--;
        double desired=Math.max(1.0,Math.min(6.0,3000.0/Math.max(1.0,rms)));
        double next=gain+(desired-gain)*(desired<gain?0.85:0.25);
        double step=(next-gain)/pcm.length;
        double scale=level/100.0;
        for(int i=0;i<pcm.length;i++){
            gain+=step;
            double v=pcm[i]*gain*scale;
            double extra=Math.abs(v)-23500;
            if(extra>0)v=Math.copySign(23500+8500*extra/(8500+extra),v);
            pcm[i]=(short)Math.round(v);
        }
        gain=next;
        return true;
    }
}
