package com.github.stenzek.duckstation;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import static com.github.stenzek.duckstation.NetplayUiKit.dpI;

/** Wire values accepted by sx_profile. An empty value follows the display name. */
final class ArcadeAvatar {
    static final String[] VALUES={"", "🎮", "⚡", "🏆", "🔥", "🐯", "🚀", "🎯", "⭐", "🐺", "🐼", "🦉", "🐉", "🦈", "💀", "🦊", "👽", "🐸", "🦇", "🐱", "👑"};
    private static final String[] TITLES={"حرف اول نام", "سایبر", "رعد", "گلادیاتور", "آذر", "ببر یخی", "فضانورد", "تک‌تیرانداز", "شوالیه", "گرگ ماه", "پاندا", "جغد شب", "اژدها", "کوسه", "دزد دریایی", "روباه", "ستاره‌گرد", "قورباغه", "خفاش", "گربه نئونی", "سلطان"};
    static String title(String value){int i=AvatarArt.index(value);return TITLES[i+1];}
    private ArcadeAvatar(){}
    static String initial(String name){
        String s=name==null?"":name.trim();
        return s.isEmpty()?"؟":s.substring(0,s.offsetByCodePoints(0,1));
    }
    static String face(JSONObject profile,String fallback){
        if(profile==null)return initial(fallback);
        String icon=profile.optString("avatar");
        if(!icon.isEmpty())return icon;
        String display=profile.optString("display").trim();
        if(display.isEmpty())display=profile.optString("username").trim();
        return initial(display.isEmpty()?fallback:display);
    }
    static String member(NetplayOnlineClient client,JSONObject member){
        String user=member.optString("username");
        String fallback=face(member,user);
        if(!member.optString("avatar").isEmpty()||user.isEmpty()||client==null||client.social==null)return fallback;
        JSONObject profile=user.equals(client.savedUsername())?client.social.plus.me:client.social.peer(user);
        if(profile==null||!user.equals(profile.optString("username")))return fallback;
        return face(profile,fallback);
    }
    static JSONObject payload(JSONObject current,String icon){
        JSONObject data=new JSONObject();
        try{
            data.put("op","sx_profile").put("avatar",icon).put("bio",current.optString("bio"));
            for(String key:new String[]{"nochat","noinvite","norequests","private"})
                data.put(key,current.optBoolean(key));
        }catch(org.json.JSONException impossible){throw new IllegalStateException(impossible);}
        return data;
    }
    interface Selection { void choose(String icon); }
    static void picker(Context c,JSONObject profile,String current,Selection listener){
        int unit=dpI(c,6);
        LinearLayout grid=new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        grid.setPadding(unit*2,unit,unit*2,unit*2);
        grid.setBackgroundColor(0xff1d192f);
        ScrollView scroll=new ScrollView(c);
        scroll.addView(grid);
        AlertDialog dialog=new AlertDialog.Builder(c).setTitle("انتخاب آواتار")
            .setView(scroll).setNegativeButton("انصراف",null).setPositiveButton("تأیید",null).create();
        TextView[] cells=new TextView[VALUES.length];
        String[] selection={current};
        TextView selectedTitle=NetplayUiKit.label(c,"",14,0xffffcc83,"Bold");selectedTitle.setGravity(Gravity.CENTER);grid.addView(selectedTitle);
        String display=profile.optString("display").trim();
        String letter=initial(display.isEmpty()?profile.optString("username"):display);
        Runnable paint=()->{
            selectedTitle.setText(title(selection[0]));
            for(int i=0;i<cells.length;i++){
                TextView cell=cells[i];
                boolean selected=VALUES[i].equals(selection[0]);
                cell.setSelected(selected);
                GradientDrawable bg=ArcadeUi.surface(c,selected?0xff563744:0xff302c46,selected?0xff39293e:0xff252239,16);
                if(selected)bg.setStroke(dpI(c,2),0xffffb558);
                cell.setBackground(NetplayUiKit.ripple(c,bg));
                cell.setContentDescription(TITLES[i]+(selected?"، انتخاب شده":""));
            }
        };
        LinearLayout row=null;
        for(int i=0;i<VALUES.length;i++){
            if(i==0||i%4==1){row=new LinearLayout(c);grid.addView(row,-1,-2);}
            final String value=VALUES[i];
            TextView cell=NetplayUiKit.label(c,i==0?letter:value,25,0xfffcf8ff,"Bold");
            if(i>0)AvatarArt.bind(cell,value,54);else cell.setText("حرف اول نام   •   "+letter);
            cells[i]=cell;cell.setGravity(Gravity.CENTER);cell.setMinHeight(dpI(c,62));
            cell.setOnClickListener(v->{selection[0]=value;paint.run();});
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
            lp.setMargins(unit/2,unit/2,unit/2,unit/2);row.addView(cell,lp);
        }
        TextView hint=NetplayUiKit.label(c,"برای حذف آواتار، حرف اول نامت را انتخاب کن.",12,0xffd0cbe4,"Medium");
        hint.setGravity(Gravity.CENTER);grid.addView(hint);
        paint.run();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            dialog.dismiss();
            if(!selection[0].equals(current))listener.choose(selection[0]);
        });
    }
}
