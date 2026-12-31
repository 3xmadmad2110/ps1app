package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import static com.github.stenzek.duckstation.NetplayUiKit.dpI;

final class ArcadeUi {
    private ArcadeUi(){}
    static String digits(int n){return String.format(new java.util.Locale("fa","IR"),"%d",n);}
    static Drawable icon(Context a,String key,int color,int size){
        String path;
        switch(key){
            case "clock": path="M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 6V12L16 14";break;
            case "download": path="M12 3V16M6 10L12 16L18 10M3 16V21H21V16";break;
            case "monitor": path="M2 4H22V17H2ZM12 17V21M7 21H17";break;
            case "game": path="M7 6H17Q21 6 22 17Q22 22 16 16H8Q2 22 2 17Q3 6 7 6ZM6 11H10M8 9V13M16 12h.2M18 10h.2";break;
            case "grid": path="M3 3H10V10H3ZM14 3H21V10H14ZM3 14H10V21H3ZM14 14H21V21H14Z";break;
            case "play": path="M6 4 20 12 6 20Z";break;
            case "lan": path="M8 3H16V9H8ZM12 9V13M5 16V13H19V16M2 16H8V21H2ZM16 16H22V21H16Z";break;
            case "home": path="M3 10 12 3 21 10V21H15V14H9V21H3Z";break;
            case "users": path="M15 21V19Q15 15 9 15T3 19V21M9 3a4 4 0 1 1 0 8 4 4 0 1 1 0-8M16 4q6 3 0 7M18 15q4 1 4 6";break;
            case "chat": path="M21 11a9 9 0 0 1-13 8L3 21 4 16A9 9 0 1 1 21 11ZM8 10H16M8 14H13";break;
            case "back": path="M15 5 8 12 15 19";break;

            case "send": path="M21 3 3 11 11 14 14 21ZM11 14 21 3";break;
            case "flash": path="M14 2 4 14H11L10 22 20 9H13Z";break;
            case "search": path="M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0M15 15 21 21";break;
            case "plus": path="M12 5V19M5 12H19";break;
            case "menu": path="M4 6H20M4 12H20M4 18H20";break;
            case "crown": path="M3 6 8 11 12 4 16 11 21 6 19 17H5ZM6 20H18";break;
            case "book": path="M12 6Q7 3 2 5V19Q7 17 12 20 17 17 22 19V5Q17 3 12 6V20";break;
            default:path="M4 12H20";
        }
        int n=NetplayUiKit.dpI(a,size);Bitmap bitmap=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);canvas.scale(n/24f,n/24f);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.9f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setColor(color);
        canvas.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(path),paint);
        Drawable drawable=new BitmapDrawable(a.getResources(),bitmap);drawable.setBounds(0,0,n,n);return drawable;
    }

    static GradientDrawable surface(Context c,int start,int end,int r){
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{start,end});
        bg.setCornerRadius(dpI(c,r));return bg;
    }
    interface Tab {void select(int index);}
    private static final String[] NAMES={"خانه","لابی","دوستان","پیام‌ها","بازی‌ها"};
    private static final String[] ICONS={"home","game","users","chat","grid"};
    static LinearLayout nav(Context c,Tab listener){
        LinearLayout row=new LinearLayout(c);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setBackgroundColor(0xff1d1b2f);
        row.setPadding(dpI(c,5),dpI(c,4),dpI(c,5),dpI(c,4));
        for(int i=0;i<5;i++){
            final int index=i;
            TextView t=NetplayUiKit.label(c,NAMES[i],11,0xffbdb8d3,"Bold");
            t.setGravity(Gravity.CENTER);t.setSingleLine(true);t.setCompoundDrawablePadding(dpI(c,3));
            t.setOnClickListener(v->listener.select(index));
            row.addView(t,new LinearLayout.LayoutParams(0,-1,1));
        }
        return row;
    }
    static void active(LinearLayout nav,int active,int requests,int unread){
        if(nav==null)return;
        Context c=nav.getContext();
        for(int i=0;i<5;i++){
            TextView t=(TextView)nav.getChildAt(i);
            boolean on=i==active;int count=i==2?requests:i==3?unread:0;
            t.setText(NAMES[i]+(count>0?" "+(count>99?"۹۹+":digits(count)):""));
            if(t.getTag()!=null&&t.isSelected()==on)continue;
            t.setTag(Boolean.TRUE);t.setSelected(on);
            int color=on?0xffffb558:0xffbdb8d3;
            t.setTextColor(color);t.setCompoundDrawables(null,icon(c,ICONS[i],color,21),null,null);
            t.setBackground(NetplayUiKit.ripple(c,surface(c,on?0xff413040:0,on?0xff2e2437:0,14)));
        }
    }
    static void send(TextView button,EditText input){
        Context c=button.getContext();
        button.setText("");button.setContentDescription("ارسال پیام");
        button.setPadding(0,dpI(c,12),0,dpI(c,12));
        button.setGravity(Gravity.CENTER_HORIZONTAL);
        button.setCompoundDrawables(null,icon(c,"send",0xff21142a,21),null,null);
        button.setHeight(dpI(c,46));
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v,id,event)->{
            if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_SEND)return false;
            button.performClick();return true;
        });
    }
    static void bubble(LinearLayout b,LinearLayout.LayoutParams lp,boolean own,boolean system){
        Context c=b.getContext();int pad=dpI(c,11),y=dpI(c,7);
        b.setPadding(pad,y,pad,y);
        lp.gravity=system?Gravity.CENTER_HORIZONTAL:own?Gravity.RIGHT:Gravity.LEFT;
        int gutter=dpI(c,32);
        lp.setMargins(own?gutter:0,dpI(c,3),!own&&!system?gutter:0,dpI(c,3));
        boolean light="light".equals(NetplayUiKit.mode);
        b.setBackground(surface(c,system?0:own?light?0xffffe8d4:0xff543644:light?0xffe2e4fa:0xff322f49,
            system?0:own?light?0xffffdcc2:0xff422b40:light?0xffeaeafa:0xff27263e,15));
    }
}
