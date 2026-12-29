package com.github.stenzek.duckstation;
import android.app.*;
import android.widget.*;
final class Shop448 {
 static void attach(Activity a, LinearLayout box,TekkenAdCheck state){
  if(!"com.farsipsx.ps1app.tekken_3".equals(a.getPackageName()))return;
  Button b=new Button(a);
  b.setText("اشتراک ویژه  •  VIP");
  b.setTextColor(0xffffcd62);
  b.setBackgroundColor(0xff242e46);
  b.setOnClickListener(v->{
   if(a.isFinishing()||a.isDestroyed())return;
   String status=state.boxVip?"اشتراک ویژه فعال است\nزمان بازی آنلاین نامحدود است.":"";
   new AlertDialog.Builder(a).setTitle("اشتراک ویژه تیکن ۳")
    .setMessage(status+"\n\nطرح‌های بازی آنلاین نامحدود\n\nیک‌ماهه  •  ۳۰ روز\nسه‌ماهه  •  ۹۰ روز\nیک‌ساله  •  ۳۶۵ روز\n\nخرید از بازار هنوز فعال نشده است.")
    .setPositiveButton("بستن",null).show();
  });
  box.addView(b,new LinearLayout.LayoutParams(-1,-2));
 }
}
