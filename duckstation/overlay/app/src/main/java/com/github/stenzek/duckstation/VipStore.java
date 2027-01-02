package com.github.stenzek.duckstation;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import org.json.JSONObject;
import static com.github.stenzek.duckstation.NetplayUiKit.dpI;

final class VipStore extends PlayerSheet {
    private static WeakReference<VipStore> visible=new WeakReference<>(null);
    final NetplayOnlineClient cl;
    final String user;
    String order="";
    private boolean paying,vip,received,loading;
    private TextView status,balance,tip,buy,restore,retry;
    private final Runnable timeout=()->{
        if(!dialog.isShowing()||!loading)return;
        loading=false;
        status.setText("پاسخی از سرور نرسید");
        tip.setText("اتصال را بررسی کن و دوباره تلاش کن.");
        controls();
    };

    static TextView launchButton(Activity a){
        TextView t=new GoldButton(a);
        t.setText("خرید اشتراک");t.setTypeface(NetplayUiKit.font(a,"Bold"));
        t.setTextSize(16);t.setTextColor(INK);t.setGravity(Gravity.CENTER);
        t.setMinHeight(dpI(a,54));t.setPadding(dpI(a,18),dpI(a,10),dpI(a,18),dpI(a,10));
        t.setBackground(NetplayUiKit.ripple(a,ArcadeUi.surface(a,0xffffdf88,0xffff9060,17)));
        t.setCompoundDrawables(ArcadeUi.icon(a,"back",INK,18),null,ArcadeUi.icon(a,"crown",INK,23),null);
        return t;
    }
    private static final class GoldButton extends TextView {
        final Paint shine=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Matrix shift=new Matrix();
        final Path outline=new Path();
        final ValueAnimator sweep=ValueAnimator.ofFloat(1.3f,-3.6f);
        GoldButton(Activity a){
            super(a);
            sweep.setDuration(4100);sweep.setRepeatCount(ValueAnimator.INFINITE);
            sweep.setInterpolator(new android.view.animation.LinearInterpolator());
            sweep.addUpdateListener(v->{
                float pos=(Float)v.getAnimatedValue();
                if(pos<-.4f||shine.getShader()==null)return;
                shift.setTranslate(pos*getWidth(),0);
                shine.getShader().setLocalMatrix(shift);
                invalidate();
            });
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            super.onSizeChanged(w,h,oldW,oldH);
            if(w<=0||h<=0)return;
            int r=dpI(getContext(),17);
            outline.reset();outline.addRoundRect(0,0,w,h,r,r,Path.Direction.CW);
            shine.setShader(new LinearGradient(-w*.1f,0,w*.12f,h*.38f,
                new int[]{0x00ffffff,0x88ffffff,0x00ffffff},null,Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas c){
            if(sweep.isRunning()&&shine.getShader()!=null)c.drawPath(outline,shine);
            super.onDraw(c);
        }
        void animateIfVisible(){
            if(sweep==null)return;
            boolean play=isAttachedToWindow()&&getWindowVisibility()==VISIBLE&&hasWindowFocus()&&isShown()
                    &&(Build.VERSION.SDK_INT<26||ValueAnimator.areAnimatorsEnabled());
            if(play&&!sweep.isStarted())sweep.start();
            else if(!play&&sweep.isStarted()){sweep.cancel();invalidate();}
        }
        @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);animateIfVisible();}
        @Override protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);animateIfVisible();}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();animateIfVisible();}
        @Override protected void onDetachedFromWindow(){sweep.cancel();super.onDetachedFromWindow();}
    }

    static void open(Activity a,NetplayOnlineClient cl,Runnable login){
        if(a==null||a.isFinishing()||a.isDestroyed()||!TekkenFriends.active(a))return;
        VipStore old=visible.get();
        if(old!=null&&old.dialog.isShowing()&&old.a==a)return;
        VipStore s=new VipStore(a,cl,login);
        visible=new WeakReference<>(s);s.show();
        if(s.buy!=null)s.reload();
    }
    VipStore(Activity a,NetplayOnlineClient client,Runnable login){
        super(a,"خرید اشتراک");cl=client;user=cl==null?"":cl.savedUsername();
        LinearLayout hero=panel(0xff5d3546,0xff32233e,0x9affbc70);
        TextView title=text("تیکن ۳   •   VIP",20,GOLD);
        title.setCompoundDrawables(null,null,ArcadeUi.icon(a,"crown",GOLD,28),null);
        title.setCompoundDrawablePadding(dp(9));hero.addView(title);
        add(hero,text("بازی آنلاین نامحدود در مدت اشتراک",15,PAPER),8);
        status=text("",13,MINT);add(hero,status,9);
        balance=text("",12,DIM);add(hero,balance,4);add(body,hero,3);
        boolean signed=cl!=null&&cl.isAuthed()&&!user.isEmpty();
        if(!signed){
            status.setText("برای دیدن وضعیت اشتراک وارد حسابت شو.");
            balance.setVisibility(View.GONE);
            if(login!=null)add(body,button("ورود و ادامه","users",true,v->{dialog.dismiss();login.run();}),12);
        }else{
            section("اشتراک آزمایشی");
            LinearLayout test=panel(0xff353255,0xff27253f,0xff8274cf);
            TextView time=text("۵ دقیقه   •   پرداخت از طریق بازار",14,PAPER);
            time.setCompoundDrawables(null,null,ArcadeUi.icon(a,"clock",MINT,20),null);
            time.setCompoundDrawablePadding(dp(6));test.addView(time);
            tip=text("",12,DIM);add(test,tip,8);
            buy=button("ادامه در بازار","crown",true,v->Shop448.start(this,false));add(test,buy,10);
            LinearLayout row=row();
            restore=button("بازیابی خرید",null,false,v->Shop448.start(this,true));
            retry=button("تازه‌سازی",null,false,v->reload());
            split(row,restore,retry);add(test,row,7);add(body,test,6);
        }
        section("طرح‌های اشتراک");
        for(String duration:new String[]{"یک‌ماهه","سه‌ماهه","یک‌ساله"}){
            LinearLayout line=row();
            line.setBackground(ArcadeUi.surface(a,0xff302c46,0xff26243b,13));
            line.setPadding(dp(12),dp(11),dp(12),dp(11));
            line.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            TextView badge=text("غیرفعال",12,DIM);
            badge.setBackground(ArcadeUi.surface(a,0xff48415e,0xff3e3951,12));
            badge.setPadding(dp(9),dp(2),dp(9),dp(2));
            line.addView(badge);
            TextView plan=text(duration,14,PAPER);plan.setPadding(dp(8),0,0,0);
            line.addView(plan,new LinearLayout.LayoutParams(0,-2,1));
            add(body,line,6);
        }
        add(body,text("اشتراک به حساب بازی متصل می‌شود. مبلغ نهایی را قبل از تأیید در بازار بررسی کن. اگر قبلاً پرداخت کردی، بازیابی خرید را بزن.",12,DIM),12);
    }
    void reload(){
        if(paying||loading||!dialog.isShowing())return;
        if(!cl.isAuthed()||!user.equals(cl.savedUsername())){dialog.dismiss();return;}
        received=false;loading=true;order="";
        status.setText("در حال دریافت وضعیت اشتراک…");balance.setText("\u2066@"+user+"\u2069");
        tip.setText("در انتظار تأیید سرور");controls();
        body.removeCallbacks(timeout);body.postDelayed(timeout,10000);
        TekkenAdCheck.sync(a,cl);
    }
    static void update(NetplayOnlineClient client,JSONObject m){
        VipStore s=visible.get();
        if(s==null||s.cl!=client||!s.dialog.isShowing()||s.buy==null||!m.has("ttLeft")||!m.has("ttVip"))return;
        if(!s.user.equals(client.savedUsername())||!client.isAuthed()){s.dialog.dismiss();return;}
        s.body.removeCallbacks(s.timeout);s.loading=false;s.received=true;
        s.vip=m.optBoolean("ttVip");s.order=m.optString("test449","");
        s.status.setText(s.vip?"اشتراک ویژه فعال است":"حساب رایگان");
        s.balance.setText("زمان آنلاین   •   "+time(m.optInt("ttLeft"))+"   •   \u2066@"+s.user+"\u2069");
        s.tip.setText(m.has("result449")?m.optString("result449"):s.vip?"تا پایان اشتراک نیازی به خرید دوباره نداری.":
            s.order.isEmpty()?"خرید آزمایشی در حال حاضر در دسترس نیست.":"فعال‌سازی پس از تأیید رسید توسط سرور انجام می‌شود.");
        s.controls();
    }
    static String time(int seconds){
        if(seconds<0)return "نامحدود";
        return ArcadeUi.digits(seconds/60)+" دقیقه و "+ArcadeUi.digits(seconds%60)+" ثانیه";
    }
    static boolean canPurchase(boolean verified,boolean busy,boolean hasOrder,boolean active,boolean restore){
        return verified&&!busy&&hasOrder&&(restore||!active);
    }
    boolean ready(boolean restore){
        return dialog.isShowing()&&cl.isAuthed()&&user.equals(cl.savedUsername())&&
            canPurchase(received,paying||loading,!order.isEmpty(),vip,restore);
    }
    void progress(boolean busy){paying=busy;if(dialog.isShowing())controls();}
    void controls(){
        buy.setText(paying?"در انتظار بازار…":received&&vip?"اشتراک فعال است":"ادامه در بازار");
        enable(buy,ready(false));enable(restore,ready(true));enable(retry,!paying&&!loading);
    }
    void enable(TextView v,boolean yes){v.setEnabled(yes);v.setAlpha(yes?1:.54f);}
    @Override void closed(){body.removeCallbacks(timeout);if(visible.get()==this)visible.clear();}
}
