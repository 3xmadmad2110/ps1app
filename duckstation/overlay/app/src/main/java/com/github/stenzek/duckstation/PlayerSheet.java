package com.github.stenzek.duckstation;

import android.app.*;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import static com.github.stenzek.duckstation.NetplayUiKit.dpI;

/** Common compact, scrollable RTL sheets with a fixed title and accessible close target. */
class PlayerSheet {
    final Activity a;
    final Dialog dialog;
    final LinearLayout body;
    final ScrollView scroll;
    static final int PAPER=0xfffcf9ff, DIM=0xffc7c3dd, GOLD=0xffffd18a, MINT=0xff8cebd7,
        INK=0xff261739, PINK=0xffffa9b5, SOFT=0xffbfaaff;
    int dp(int n){return dpI(a,n);}
    PlayerSheet(Activity activity,String title){
        a=activity;
        dialog=new Dialog(a,android.R.style.Theme_Material_Dialog_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        LinearLayout shell=col();shell.setBackground(ArcadeUi.surface(a,0xff252039,0xff171629,24));
        shell.setPadding(dp(14),dp(6),dp(14),dp(10));
        LinearLayout top=row();
        TextView heading=text(title,18,PAPER);
        if(android.os.Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        top.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        heading.setGravity(Gravity.CENTER);
        TextView close=text("×",24,PINK);
        close.setGravity(Gravity.CENTER);close.setContentDescription("بستن");
        close.setOnClickListener(v->dialog.dismiss());
        top.addView(close,dp(48),dp(48));
        top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(new Space(a),dp(48),dp(1));
        shell.addView(top,-1,-2);
        scroll=new ScrollView(a);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setVerticalScrollBarEnabled(false);
        body=col();body.setPadding(0,0,0,dp(6));scroll.addView(body,-1,-2);
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(shell);
        dialog.setOnDismissListener(d->closed());
    }
    void show(){
        if(a.isFinishing()||a.isDestroyed()||dialog.isShowing())return;
        dialog.show();
        Window w=dialog.getWindow();
        if(w==null)return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setDimAmount(.65f);
        android.util.DisplayMetrics metrics=a.getResources().getDisplayMetrics();
        int maxH=Math.min(dp(710),(int)(metrics.heightPixels*.88f));
        int maxW=Math.min(dp(440),metrics.widthPixels-dp(20));
        w.setLayout(maxW,maxH);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        body.setAlpha(.5f);body.setTranslationY(dp(8));
        body.animate().translationY(0).alpha(1).setDuration(180).start();
    }
    void closed(){}
    LinearLayout col(){
        LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);l.setBaselineAligned(false);return l;
    }
    LinearLayout row(){LinearLayout l=col();l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    TextView text(String s,int size,int color){
        TextView t=NetplayUiKit.label(a,s,size,color,size>=14?"Bold":"Medium");
        t.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);t.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        t.setIncludeFontPadding(true);return t;
    }
    LinearLayout panel(int begin,int end,int outline){
        LinearLayout l=col();GradientDrawable g=ArcadeUi.surface(a,begin,end,18);
        g.setStroke(dp(1),outline);l.setBackground(g);
        int p=dp(13);l.setPadding(p,p,p,p);return l;
    }
    void add(LinearLayout l,View child,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);l.addView(child,lp);
    }
    void split(LinearLayout l,View right,View left){
        l.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        l.addView(left,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=dp(7);l.addView(right,lp);
    }
    TextView button(String title,String icon,boolean primary,View.OnClickListener action){
        int color=primary?INK:PAPER;
        TextView t=text(title,14,color);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(48));
        t.setPadding(dp(9),dp(8),dp(9),dp(8));
        if(icon!=null){
            t.setCompoundDrawables(null,null,ArcadeUi.icon(a,icon,primary?INK:GOLD,18),null);
            t.setCompoundDrawablePadding(dp(6));
        }
        t.setBackground(NetplayUiKit.ripple(a,primary?ArcadeUi.surface(a,0xffffda85,0xffff9369,14):ArcadeUi.surface(a,0xff39354f,0xff2a263f,14)));
        t.setOnClickListener(action);return t;
    }
    void section(String title){add(body,text(title,13,SOFT),13);}
    void toast(String msg){Toast.makeText(a,msg,Toast.LENGTH_SHORT).show();}
    static Activity host(Context context){
        Context c=context;
        while(c instanceof android.content.ContextWrapper && !(c instanceof Activity))c=((android.content.ContextWrapper)c).getBaseContext();
        return c instanceof Activity?(Activity)c:null;
    }
}
