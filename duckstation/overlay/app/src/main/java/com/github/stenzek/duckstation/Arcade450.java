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
        LinearLayout x=new LinearLayout(a);x.setBaselineAligned(false);x.setGravity(Gravity.CENTER);x.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);return x;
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
    void open(boolean friends){route(friends?1:0);}
    void route(int kind){
        if(a.isFinishing()||a.getSupportFragmentManager().isStateSaved()||a.getSupportFragmentManager().findFragmentByTag("NetplayFlow")!=null)return;
        NetplayOnlineFlowDialogFragment f=new NetplayOnlineFlowDialogFragment();
        Bundle args=new Bundle();args.putString("game",BuildConfig.GAME_NAME);args.putBoolean("arcFriends",kind==1||kind==2);args.putBoolean("arcInbox",kind==2);args.putBoolean("arcWallet",kind==3);args.putBoolean("arcRooms",true);
        f.setArguments(args);f.show(a.getSupportFragmentManager(),"NetplayFlow");
    }
    Arcade450(GameLauncherActivity activity){
        a=activity;NetplayUiKit.initDpScale(a);NetplayUiKit.reload(a);panel=a.findViewById(R.id.ps1_panel);
        FrameLayout hero=a.findViewById(R.id.ps1_cover_click);
        TextView english=a.findViewById(R.id.ps1_game_name),fa=a.findViewById(R.id.ps1_game_name_fa);
        TextView download=a.findViewById(R.id.ps1_btn_download),manual=a.findViewById(R.id.ps1_btn_manual),play=a.findViewById(R.id.ps1_btn_play),net=a.findViewById(R.id.ps1_btn_netplay);
        TextView graphics=a.findViewById(R.id.ps1_btn_settings),pad=a.findViewById(R.id.ps1_btn_pad);

        panel.removeAllViews();panel.setPadding(dp(12),dp(12),dp(12),dp(12));
        panel.setBackgroundColor(Color.TRANSPARENT);
        panel.getLayoutParams().width=Math.min(dp(445),a.getResources().getDisplayMetrics().widthPixels-dp(6));
        ((LinearLayout.LayoutParams)panel.getLayoutParams()).topMargin=0;
        hero.setPadding(0,0,0,0);hero.setBackground(bg(0xff342439,0xff181428,18));hero.setClipToOutline(true);
        View veil=new View(a);veil.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0x110b0a18,0x40121023,0xee170f22}));
        hero.addView(veil,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        LinearLayout titles=new LinearLayout(a);titles.setOrientation(LinearLayout.VERTICAL);titles.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        titles.setPadding(dp(10),0,dp(16),0);
        english.setTextColor(0xffffd6a0);english.setTextSize(13);english.setLetterSpacing(.10f);english.setGravity(Gravity.RIGHT);english.setShadowLayer(0,0,0,0);
        fa.setTextColor(white);fa.setTextSize(25);fa.setGravity(Gravity.RIGHT);fa.setTypeface(NetplayUiKit.font(a,"Bold"));
        titles.addView(english,lp(MATCH_PARENT,WRAP_CONTENT,0));titles.addView(fa,lp(MATCH_PARENT,WRAP_CONTENT,2));
        stats=label("");stats.setGravity(Gravity.RIGHT);stats.setTextColor(mint);stats.setTextSize(12);
        titles.addView(stats,lp(MATCH_PARENT,WRAP_CONTENT,3));
        hero.addView(titles,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        panel.addView(hero,lp(MATCH_PARENT,dp(142),0));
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
        TextView clock=label("زمان آنلاین");clock.setTextSize(13);clock.setTextColor(white);clock.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        clock.setCompoundDrawables(null,null,glyph("clock",white,18),null);clock.setCompoundDrawablePadding(dp(6));
        LinearLayout time=row();time.setBackground(bg(0xff222136,0xff1a192a,14));time.setPadding(dp(10),dp(6),dp(10),dp(6));
        pair(time,clock,false);TextView add=label("افزایش زمان");add.setTextColor(amber);add.setTextSize(12);add.setBackground(bg(0xff392935,0xff342733,10));
        add.setPadding(dp(12),0,dp(12),0);time.addView(add,lp(WRAP_CONTENT,dp(42),0));time.setOnClickListener(v->route(3));panel.addView(time,lp(MATCH_PARENT,WRAP_CONTENT,10));
        balance=clock;
        style(manual,amber,0xff342b38,0xff2a2332);manual.setText("افزودن دستی دیتا و بایوس");panel.addView(manual,lp(MATCH_PARENT,WRAP_CONTENT,9));

        LinearLayout rows=new LinearLayout(a);rows.setOrientation(LinearLayout.VERTICAL);rows.setBackground(bg(0xff242338,0xff1d1c30,18));
        panel.addView(rows,lp(MATCH_PARENT,WRAP_CONTENT,10));
        data=label("دیتای بازی");data.setOnClickListener(v->a.arcData());item(rows,data,"download","دیتای بازی");
        item(rows,graphics,"monitor","گرافیک");item(rows,pad,"game","تاچ و دسته");
        TextView store=label("بازی‌ها");store.setOnClickListener(v->a.findViewById(R.id.ps1_menu_store).performClick());
        item(rows,store,"grid","فهرست بازی‌ها");
        LinearLayout lower=row();
        TextView sub=label("اشتراک"),guide=label("راهنما");
        style(sub,amber,0xff3a2a34,0xff322637);style(guide,white,0xff343247,0xff2b293e);
        sub.setOnClickListener(v->route(3));guide.setOnClickListener(v->help());
        icon(sub,"crown",amber);icon(guide,"book",white);pair(lower,sub,false);pair(lower,guide,true);panel.addView(lower,lp(MATCH_PARENT,WRAP_CONTENT,10));
        icon(net,"game",0xff21142a);icon(play,"play",white);icon(lan,"lan",mint);
        FrameLayout root=(FrameLayout)a.findViewById(R.id.ps1_sparks).getParent();
        ScrollView scroll=(ScrollView)a.findViewById(R.id.ps1_stack).getParent();
        ((FrameLayout.LayoutParams)scroll.getLayoutParams()).bottomMargin=dp(69);((FrameLayout.LayoutParams)scroll.getLayoutParams()).topMargin=dp(58);
        root.setBackground(bg(0xff241e36,0xff100f1e,0));
        a.findViewById(R.id.ps1_brand_footer).setVisibility(View.GONE);
        bar=ArcadeUi.nav(a, pos->{
            if(pos==0)scroll.smoothScrollTo(0,0);
            else if(pos==4)store.performClick();
            else route(pos-1);
        });
        ArcadeUi.active(bar,0,0,0);
        root.addView(bar,root.indexOfChild(scroll)+1,new FrameLayout.LayoutParams(MATCH_PARENT,dp(64),Gravity.BOTTOM));
        LinearLayout head=row();head.setPadding(dp(10),0,dp(10),0);
        avatar=label("");avatar.setTextSize(20);avatar.setBackground(bg(0xff493049,0xff2e283f,16));
        avatar.setContentDescription("آواتار من");avatar.setOnClickListener(v->{
            NetplayOnlineClient cl=NetplayOnlineClient.peek();
            if(cl!=null&&cl.isAuthed()&&cl.social!=null&&cl.social.plus.me.has("username"))
                cl.social.plus.chooseAvatar(a,avatar);
            else route(1);
        });
        LinearLayout.LayoutParams avp=lp(dp(44),dp(44),0);avp.setMarginEnd(dp(6));head.addView(avatar,avp);
        account=label("خانه");account.setTextSize(16);account.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        account.setSingleLine(true);account.setEllipsize(TextUtils.TruncateAt.END);account.setOnClickListener(v->route(1));
        pair(head,account,false);TextView inbox=label("");inbox.setContentDescription("پیام‌ها");inbox.setCompoundDrawables(null,glyph("chat",white,21),null,null);inbox.setGravity(Gravity.CENTER_HORIZONTAL);inbox.setPadding(0,dp(12),0,0);inbox.setOnClickListener(v->route(2));head.addView(inbox,lp(dp(44),dp(46),0));
        head.setBackgroundColor(0xff211e33);FrameLayout.LayoutParams hp=new FrameLayout.LayoutParams(MATCH_PARENT,dp(58),Gravity.TOP);hp.setMarginStart(dp(62));
        ImageButton menu=a.findViewById(R.id.ps1_burger);
        ((FrameLayout.LayoutParams)menu.getLayoutParams()).topMargin=dp(8);
        menu.setBackground(bg(0xff302d43,0xff242138,14));
        root.addView(head,root.indexOfChild(scroll)+1,hp);refresh();
    }
    LinearLayout bar;
    TextView account,balance,data,stats,avatar;
    static String lastStats="";
    static long statsAt;
    void refresh(){
        NetplayOnlineClient cl=NetplayOnlineClient.peek();
        boolean ok=cl!=null&&cl.isAuthed();
        avatar.setVisibility(ok&&cl.social!=null&&cl.social.plus.enabled?View.VISIBLE:View.GONE);
        if(ok&&cl.social!=null)avatar.setText(ArcadeAvatar.face(cl.social.plus.me,cl.savedUsername()));
        else icon(account,"users",mint);
        if(ok&&cl.social!=null)account.setCompoundDrawables(null,null,null,null);
        int requests=0;
        if(ok&&cl.lastFriends()!=null){
            org.json.JSONArray list=cl.lastFriends().optJSONArray("incoming");
            requests=list==null?0:list.length();
        }
        ArcadeUi.active(bar,0,requests,ok&&cl.social!=null?cl.social.total():0);
        account.setText(ok?(cl.savedDisplay().isEmpty()?cl.savedUsername():cl.savedDisplay()):"خانه");
        boolean recent=android.os.SystemClock.elapsedRealtime()-statsAt<60000&&!lastStats.isEmpty();
        stats.setText(recent?lastStats:"");
        stats.setVisibility(recent?View.VISIBLE:View.GONE);
        balance.setText(ok&&cl.savedUsername().equals(lastUser)&&android.os.SystemClock.elapsedRealtime()-lastAt<90000?
            (left<0?"زمان نامحدود":"آخرین زمان • "+ArcadeUi.digits(left/60)+" دقیقه و "+ArcadeUi.digits(left%60)+" ثانیه"):"زمان آنلاین");
    }
    static String lastUser="";static int left;static long lastAt;
    void item(LinearLayout box,TextView v,String key,String text){
        detach(v);
        if(box.getChildCount()>0){View div=new View(a);div.setBackgroundColor(0x10ffffff);box.addView(div,lp(MATCH_PARENT,1,0));}
        style(v,white,0,0);v.setText(text);v.setTextSize(14);v.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        v.setPadding(dp(14),0,dp(14),0);v.setCompoundDrawablePadding(dp(10));
        v.setCompoundDrawables(glyph("back",0xffb6b1cc,16),null,glyph(key,amber,20),null);box.addView(v,lp(MATCH_PARENT,WRAP_CONTENT,0));
    }
    void icon(TextView v,String key,int color){
        v.setCompoundDrawables(null,null,glyph(key,color,17),null);v.setCompoundDrawablePadding(dp(4));
    }
    Drawable glyph(String key,int color,int size){
        return ArcadeUi.icon(a,key,color,size);
    }
    void help(){
        new android.app.AlertDialog.Builder(a).setTitle("راهنمای بازی").setMessage("برای شروع، دیتای بازی و بایوس را آماده کن. برای بازی با دوستان از لابی وارد شو. برای شبکهٔ محلی هر دو دستگاه را به یک وای‌فای یا هات‌اسپات وصل کن. در بازی آنلاین ذخیره و بارگذاری مهمان به تأیید میزبان نیاز دارد.").setPositiveButton("متوجه شدم",null).show();
    }
}

