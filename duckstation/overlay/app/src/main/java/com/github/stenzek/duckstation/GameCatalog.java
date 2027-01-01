package com.github.stenzek.duckstation;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.util.*;

final class GameCatalog {
    private static final String[][] games = {{"tekken_3", "تیکن ۳", "https://cafebazaar.ir/app/com.farsipsx.ps1app.tekken_3"},
        {"wining_eleven_3", "وینینگ الون ۳", "https://cafebazaar.ir/app/com.farsipsx.ps1app.wining_eleven_3"},
        {"harvest_moon_back_to_nature", "هاروست مون", "https://cafebazaar.ir/app/com.farsipsx2"},
        {"driver_2_disc_1", "درایور ۲ · دیسک ۱", "https://cafebazaar.ir/app/com.farsipsx.ps1app.driver_2_disc_1"},
        {"medal_of_honor", "مدال افتخار", "https://cafebazaar.ir/app/com.farsipsx.ps1app.medal_of_honor"},
        {"silent_hill", "سایلنت هیل", "https://cafebazaar.ir/app/com.farsipsx.ps1app.silent_hill"},
        {"xenogears_disc_1", "زنوگیرز · دیسک ۱", "https://cafebazaar.ir/app/com.farsipsx"}};
    private final Context c;
    private final LobbyFeed feed;
    private final LinearLayout others;
    private final NetplayOnlineFlowDialogFragment flow;
    private final LinearLayout browser;
    private final ScrollView sc;
    private final TextView toggle;
    TekkenPlacements.Slot lobbyAd;
    void display(){
        boolean rooms=flow.catalogOpen;
        browser.setVisibility(rooms?View.VISIBLE:View.GONE);
        if(rooms&&lobbyAd!=null&&lobbyAd.isAttachedToWindow())
            lobbyAd.load("lobby",R.string.tekken_native_lobby,1);
        others.setVisibility(rooms?View.GONE:View.VISIBLE);
        total.setVisibility(rooms?View.GONE:View.VISIBLE);
        toggle.setText(rooms?"تغییر بازی":"اتاق‌های من");
        flow.mTitleView.setText(rooms?"لابی آنلاین":"بازی‌ها");
        flow.updateNav();
        sc.scrollTo(0,0);
    }
    private TextView currentTitle;
    private JSONObject latest;
    private String[][] shown;
    private static volatile String[][] socialRows=games;
    static String[] socialGame(String slug){
        for(String[] r:socialRows)if(r.length>=3&&slug.equals(r[0]))return r;
        for(String[] r:games)if(slug.equals(r[0]))return r;
        return new String[]{slug,slug,"https://cafebazaar.ir/app/com.farsipsx.ps1app."+slug};
    }
    private final Map<String,ImageView> covers=new HashMap<>();
    private final Map<String,TextView> stats=new LinkedHashMap<>();
    private final TextView total;
    private final LinearLayout list;
    private static final int MATCH=-1, WRAP=-2;
    static String id(Context c) {
        String pkg=c.getPackageName();
        for(String[] g:games) if(pkg.equals("com.farsipsx.ps1app."+g[0])) return g[0];
        return c.getString(R.string.ps1_game_slug);
    }
    private int dp(int x){return NetplayUiKit.dpI(c,x);}
    private LinearLayout box(boolean row){
        LinearLayout l=new LinearLayout(c);
        l.setOrientation(row?0:1);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return l;
    }
    private TextView text(String s,int size,int color){
        TextView t=NetplayUiKit.label(c,s,size,color,"Bold");
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        return t;
    }
    private GradientDrawable bg(int a,int b,int edge){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});
        d.setCornerRadius(dp(17));
        if(edge!=0)d.setStroke(dp(1),edge);
        return d;
    }
    private void add(View v){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH,WRAP);
        lp.topMargin=dp(9);
        list.addView(v,lp);
    }
    private ImageView cover(String[] g,int size){
        ImageView im=new ImageView(c);
        im.setScaleType(ImageView.ScaleType.CENTER_CROP);
        im.setBackground(bg(0xff282039,0xff152135,0));
        im.setClipToOutline(true);
        im.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        if(g[0].equals(id(c)) && g[2].isEmpty()){
            im.setImageResource(R.drawable.ps1_cover);
            return im;
        }
        try(java.io.InputStream in=c.getAssets().open("catalog/"+g[0]+".jpg")){
            BitmapFactory.Options opt=new BitmapFactory.Options();
            opt.inSampleSize=2;
            im.setImageBitmap(BitmapFactory.decodeStream(in,null,opt));
        }catch(java.io.IOException e){im.setImageResource(c.getApplicationInfo().icon);}
        return im;
    }
    GameCatalog(NetplayOnlineFlowDialogFragment f,Context context,LinearLayout rooms){
        c=context;
        feed=new LobbyFeed(c,this);
        others=box(false);
        flow=f;browser=rooms;sc=new ScrollView(c);
        list=box(false);
        list.setGravity(Gravity.TOP);
        list.setPadding(dp(12),0,dp(12),dp(14));
        sc.addView(list);
        f.mCard.addView(sc,MATCH,MATCH);
        total=text("در حال دریافت آمار…",13,NetplayUiKit.T.txt);

        String current=id(c);
        String name=BuildConfig.GAME_NAME_FA.isEmpty()?BuildConfig.GAME_NAME:BuildConfig.GAME_NAME_FA;
        String[] selected={current,name,""};
        for(String[] item:games)if(current.equals(item[0]))selected=item;
        {
            String[] g=selected;
            LinearLayout holder=box(false);
            holder.setPadding(dp(12),dp(10),dp(12),dp(10));
            holder.setBackground(bg(0xff44243d,0xff241e38,0x55ff9667));
            add(holder);
            LinearLayout head=card(g,true);
            holder.addView(head);
            toggle=text("",12,0xffffc38c);toggle.setGravity(Gravity.CENTER);
            toggle.setBackground(NetplayUiKit.ripple(c,bg(0xff523345,0xff3d293e,0)));
            toggle.setPadding(dp(10),0,dp(10),0);
            head.addView(toggle,new LinearLayout.LayoutParams(WRAP,dp(44)));
            View.OnClickListener click=v->{f.catalogOpen=!f.catalogOpen;display();
                if(f.catalogOpen)f.client().listRooms(f.mSearchText);};
            head.setOnClickListener(click);toggle.setOnClickListener(click);
        }
        add(rooms);add(total);
        add(others);
        apply(games);display();
        sc.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){feed.start();}
            public void onViewDetachedFromWindow(View v){feed.stop();}
        });
        if(sc.isAttachedToWindow())feed.start();
    }
    void apply(String[][] rows){
        String current=id(c);
        if(!Arrays.deepEquals(rows,shown)){
            shown=rows;socialRows=rows;
            others.removeAllViews();
            stats.keySet().retainAll(Collections.singleton(current));
            covers.keySet().retainAll(Collections.singleton(current));
            for(String[] game:rows){
                if(current.equals(game[0])){
                    currentTitle.setText(game[1]);
                    continue;
                }
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH,WRAP);
                lp.topMargin=dp(9);
                others.addView(card(game,false),lp);
            }
            if(latest!=null)update(latest);
        }
        if(rows!=games)for(Map.Entry<String,ImageView> e:covers.entrySet())
            feed.picture(e.getValue(),e.getKey());
    }
    private LinearLayout card(String[] g,boolean active){
        LinearLayout row=box(true);
        if(!active){
            row.setPadding(dp(10),dp(10),dp(10),dp(10));
            row.setBackground(NetplayUiKit.ripple(c,bg(0xff242138,0xff171a2d,0xff393449)));
            row.setOnClickListener(v->market(g));
        }
        ImageView image=cover(g,active?58:50);
        covers.put(g[0],image);
        row.addView(image);
        LinearLayout info=box(false);
        info.setPadding(dp(10),0,dp(10),0);
        row.addView(info,new LinearLayout.LayoutParams(0,WRAP,1));

        TextView title=text(g[1],active?17:14,Color.WHITE);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(active)currentTitle=title;
        info.addView(title);
        TextView count=text("…",12,0xff72e5bf);
        info.addView(count);
        stats.put(g[0],count);
        if(!active){
            ImageView dl=new ImageView(c);
            dl.setImageResource(android.R.drawable.stat_sys_download_done);
            dl.setColorFilter(0xffffac83);
            dl.setContentDescription("دانلود از کافه‌بازار");
            dl.setBackground(bg(0xff453040,0xff362739,0));
            dl.setPadding(dp(7),dp(7),dp(7),dp(7));
            row.addView(dl,dp(36),dp(36));
        }
        return row;
    }
    private String counts(int r,int p){return String.format(new Locale("fa","IR"),"%d اتاق   ·   %d نفر آنلاین",r,p);}
    void update(JSONObject data){
        latest=data;
        int rooms=0,players=0;
        boolean complete=true;
        for(Map.Entry<String,TextView> e:stats.entrySet()){
            JSONObject a=data==null?null:data.optJSONObject(e.getKey());
            if(a==null){e.getValue().setText("آمار در دسترس نیست");complete=false;continue;}
            int r=a.optInt("rooms"),p=a.optInt("online");
            rooms+=r;players+=p;
            e.getValue().setText(counts(r,p));
            if(e.getKey().equals(id(c))){
                Arcade450.lastStats=counts(r,p);
                Arcade450.statsAt=android.os.SystemClock.elapsedRealtime();
            }
        }
        total.setText(complete?"مجموع بازی‌ها   •   "+counts(rooms,players):"آمار کامل دریافت نشد");
    }
    private void market(String[] g){
        Dialog d=new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=box(false);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(20),dp(22),dp(20),dp(16));
        body.setBackground(bg(0xff292239,0xff141728,0xff493950));
        ImageView art=cover(g,88);
        ImageView source=covers.get(g[0]);
        if(source!=null && source.getDrawable()!=null && source.getDrawable().getConstantState()!=null)art.setImageDrawable(source.getDrawable().getConstantState().newDrawable());
        body.addView(art);
        body.addView(text(g[1],18,Color.WHITE));
        TextView note=text("برای دیدن اتاق‌ها و پیوستن به بازیکن‌ها، این بازی رو از کافه‌بازار نصب کن.",14,0xffddd7ef);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0,dp(10),0,dp(14));
        body.addView(note);
        TextView go=text("دانلود از کافه‌بازار",15,Color.WHITE);
        go.setGravity(Gravity.CENTER);
        go.setBackground(NetplayUiKit.ripple(c,bg(0xff098c68,0xff097558,0)));
        go.setOnClickListener(v->{
            try{c.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(g[2])));d.dismiss();}
            catch(ActivityNotFoundException ex){note.setText("مرورگر یا کافه‌بازار نصب نیست.");}
        });
        body.addView(go,MATCH,dp(50));
        TextView cancel=text("بازگشت",14,Color.WHITE);
        cancel.setGravity(Gravity.CENTER);
        cancel.setOnClickListener(v->d.dismiss());
        body.addView(cancel,MATCH,dp(48));
        d.setContentView(body);
        Window w=d.getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.setGravity(Gravity.BOTTOM);
        d.show();
        w.setLayout(Math.min(dp(460),c.getResources().getDisplayMetrics().widthPixels),WRAP);
    }
}
