package com.github.stenzek.duckstation;

import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.ColorStateList;
import android.view.*;
import android.widget.*;
import android.os.Bundle;
import android.text.TextUtils;
import static android.view.ViewGroup.LayoutParams.*;

final class Arcade450 {
    final GameLauncherActivity a;
    final LinearLayout panel;
    final int white=0xfffaf8ff, amber=0xffffb558, mint=0xff78eed0;
    int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    LinearLayout.LayoutParams lp(int w,int h,int top){
        LinearLayout.LayoutParams x=new LinearLayout.LayoutParams(w,h);x.topMargin=dp(top);return x;
    }
    GradientDrawable bg(int c,int end,int radius){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{c,end});
        g.setCornerRadius(dp(radius));return g;
    }
    LinearLayout row(){
        LinearLayout x=new LinearLayout(a);x.setGravity(Gravity.CENTER);x.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);return x;
    }
    TextView label(String t){
        TextView v=new TextView(a);v.setText(t);v.setTypeface(NetplayUiKit.font(a,"Bold"));v.setGravity(Gravity.CENTER);
        v.setTextColor(white);v.setTextSize(14);return v;
    }
    void style(TextView v,int fg,int start,int end){
        v.setBackgroundTintList(null);v.setStateListAnimator(null);v.setElevation(0);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),bg(start,end,14),bg(white,white,14)));
        v.setTextColor(fg);v.setTypeface(NetplayUiKit.font(a,"Bold"));v.setTextSize(14);
        v.setGravity(Gravity.CENTER);v.setMinWidth(0);v.setMinimumWidth(0);v.setMinHeight(dp(48));v.setMinimumHeight(dp(48));
        v.setPadding(dp(6),dp(6),dp(6),dp(6));v.setAllCaps(false);v.setMaxLines(2);
    }
    void detach(View v){if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);}
    void pair(LinearLayout r,TextView v,boolean gap){
        detach(v);LinearLayout.LayoutParams p=lp(0,WRAP_CONTENT,0);p.weight=1;if(gap)p.setMarginStart(dp(8));r.addView(v,p);
    }
    void open(boolean friends){
        if(a.isFinishing()||a.getSupportFragmentManager().isStateSaved()||a.getSupportFragmentManager().findFragmentByTag("NetplayFlow")!=null)return;
        NetplayOnlineFlowDialogFragment f=new NetplayOnlineFlowDialogFragment();
        Bundle args=new Bundle();args.putString("game",BuildConfig.GAME_NAME);args.putBoolean("arcFriends",friends);args.putBoolean("arcRooms",true);
        f.setArguments(args);f.show(a.getSupportFragmentManager(),"NetplayFlow");
    }
    Arcade450(GameLauncherActivity activity){
        a=activity;panel=a.findViewById(R.id.ps1_panel);
        FrameLayout hero=a.findViewById(R.id.ps1_cover_click);
        TextView english=a.findViewById(R.id.ps1_game_name),fa=a.findViewById(R.id.ps1_game_name_fa);
        TextView download=a.findViewById(R.id.ps1_btn_download),manual=a.findViewById(R.id.ps1_btn_manual),play=a.findViewById(R.id.ps1_btn_play),net=a.findViewById(R.id.ps1_btn_netplay);
        TextView graphics=a.findViewById(R.id.ps1_btn_settings),pad=a.findViewById(R.id.ps1_btn_pad);

        panel.removeAllViews();panel.setPadding(dp(12),dp(12),dp(12),dp(12));
        panel.setBackground(bg(0xff241e36,0xff121220,24));
        panel.getLayoutParams().width=Math.min(dp(445),a.getResources().getDisplayMetrics().widthPixels-dp(20));
        ((LinearLayout.LayoutParams)panel.getLayoutParams()).topMargin=dp(55);
        hero.setPadding(0,0,0,0);hero.setBackground(bg(0xff342439,0xff181428,18));hero.setClipToOutline(true);
        View veil=new View(a);veil.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0x110b0a18,0x40121023,0xee170f22}));
        hero.addView(veil,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        LinearLayout titles=new LinearLayout(a);titles.setOrientation(LinearLayout.VERTICAL);titles.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        titles.setPadding(dp(10),0,dp(16),0);
        english.setTextColor(0xffffd6a0);english.setTextSize(13);english.setLetterSpacing(.10f);english.setGravity(Gravity.RIGHT);english.setShadowLayer(0,0,0,0);
        fa.setTextColor(white);fa.setTextSize(25);fa.setGravity(Gravity.RIGHT);fa.setTypeface(NetplayUiKit.font(a,"Bold"));
        titles.addView(english,lp(MATCH_PARENT,WRAP_CONTENT,0));titles.addView(fa,lp(MATCH_PARENT,WRAP_CONTENT,2));
        hero.addView(titles,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        panel.addView(hero,lp(MATCH_PARENT,dp(154),0));
        style(play,white,0xff416dea,0xff448aff);play.setText("بازی آفلاین");
        style(net,0xff21142a,0xffff846a,amber);net.setText("بازی آنلاین");net.setOnClickListener(v->open(false));
        style(download,white,0xff416dea,0xff448aff);
        LinearLayout games=row();pair(games,net,false);
        LinearLayout slot=new LinearLayout(a);slot.setOrientation(LinearLayout.VERTICAL);
        slot.addView(play,lp(MATCH_PARENT,WRAP_CONTENT,0));slot.addView(download,lp(MATCH_PARENT,WRAP_CONTENT,0));
        LinearLayout.LayoutParams sp=lp(0,WRAP_CONTENT,0);sp.weight=1;sp.setMarginStart(dp(8));games.addView(slot,sp);
        panel.addView(games,lp(MATCH_PARENT,WRAP_CONTENT,12));
        TextView lan=label("شبکهٔ محلی");style(lan,mint,0xff183c40,0xff143038);
        lan.setOnClickListener(v->{
            if(!a.getSupportFragmentManager().isStateSaved()&&a.getSupportFragmentManager().findFragmentByTag("NetplayLobby")==null)
                new NetplayLobbyDialogFragment().show(a.getSupportFragmentManager(),"NetplayLobby");
        });
        panel.addView(lan,lp(MATCH_PARENT,WRAP_CONTENT,9));
        style(manual,amber,0xff342b38,0xff2a2332);manual.setText("افزودن دستی دیتا و بایوس");panel.addView(manual,lp(MATCH_PARENT,WRAP_CONTENT,9));
        LinearLayout tools=row();style(graphics,white,0xff302e46,0xff24243a);graphics.setText("گرافیک");
        style(pad,white,0xff302e46,0xff24243a);pad.setText("تاچ و دسته");
        pair(tools,graphics,false);pair(tools,pad,true);panel.addView(tools,lp(MATCH_PARENT,WRAP_CONTENT,10));
        LinearLayout tabs=row();tabs.setBackground(bg(0xff211f33,0xff1d1b30,15));
        String[] names={"اتاق‌ها","دوستان","بازی‌ها"};
        int[] icons={android.R.drawable.ic_menu_compass,android.R.drawable.ic_menu_myplaces,android.R.drawable.ic_dialog_dialer};
        for(int i=0;i<3;i++){
            TextView t=label(names[i]);t.setTextSize(12);t.setTextColor(i==0?amber:0xffddd8f4);
            Drawable icon=a.getResources().getDrawable(icons[i],a.getTheme()).mutate();icon.setTint(t.getCurrentTextColor());icon.setBounds(0,0,dp(21),dp(21));
            t.setCompoundDrawables(null,icon,null,null);t.setCompoundDrawablePadding(dp(3));t.setMinHeight(dp(61));t.setBackgroundResource(android.R.drawable.list_selector_background);
            final int pos=i;t.setOnClickListener(v->{if(pos==2)a.findViewById(R.id.ps1_menu_store).performClick();else open(pos==1);});
            pair(tabs,t,false);
        }
        panel.addView(tabs,lp(MATCH_PARENT,WRAP_CONTENT,11));
    }
}
