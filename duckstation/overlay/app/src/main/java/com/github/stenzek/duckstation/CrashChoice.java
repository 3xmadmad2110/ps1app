package com.github.stenzek.duckstation;

import android.app.*;
import android.content.Context;
import android.widget.*;
import java.io.File;
import java.io.IOException;

/** Upload is opt-in on each installation. Automatic collection stays off. */
final class CrashChoice {
    private static boolean available;
    private static File consent(Context c){return new File(c.getNoBackupFilesDir(),"crash-consent-v1");}
    static void start(Context c){
        if(!TekkenFriends.active(c))return;
        try{
            boolean enabled=consent(c).isFile();
            // Other builds do not include Firebase. Never set a persistent auto-upload override.
            Class<?> api=Class.forName("com.google.firebase.crashlytics.FirebaseCrashlytics");
            Object sdk=api.getMethod("getInstance").invoke(null);
            api.getMethod(enabled?"sendUnsentReports":"deleteUnsentReports").invoke(sdk);
            available=true;
        }catch(Exception | LinkageError unavailable){available=false;}
    }
    static void attach(Activity a,LinearLayout drawer){
        if(!available)return;
        TextView entry=(TextView)drawer.getChildAt(0);
        String version=entry.getText().toString();
        Runnable refresh=()->entry.setText(version+"\nگزارش خطا   •   "+(consent(a).isFile()?"روشن":"خاموش"));
        entry.setMinHeight(NetplayUiKit.dpI(a,48));
        refresh.run();
        entry.setOnClickListener(v->{
            boolean on=consent(a).isFile();
            new AlertDialog.Builder(a).setTitle("گزارش اختیاری خطا")
                .setMessage("اگر موافق باشی، در اجرای بعدی گزارش خطاهای این دستگاه به Firebase Crashlytics فرستاده می‌شود. گزارش شامل مدل گوشی، نسخهٔ اندروید و بازی، شناسهٔ نصب و اطلاعات فنی خطاست. نام بازیکن و گفت‌وگوها را به گزارش اضافه نمی‌کنیم.\n\nمی‌توانی هر وقت خواستی ارسال را از همین‌جا متوقف کنی. گزارش‌های قبلی روی سرور باقی می‌مانند.")
                .setNegativeButton("انصراف",null)
                .setPositiveButton(on?"توقف ارسال":"موافقم، فعال کن",(d,i)->{
                    try{
                        File file=consent(a);
                        if(on)file.delete();else file.createNewFile();
                        if(file.isFile()==on)throw new IOException();
                        refresh.run();
                        Toast.makeText(a,on?"ارسال گزارش متوقف شد":"ارسال از اجرای بعد فعال می‌شود",Toast.LENGTH_SHORT).show();
                    }catch(IOException|SecurityException error){
                        Toast.makeText(a,"ذخیرهٔ انتخاب ممکن نشد",Toast.LENGTH_SHORT).show();
                    }
                }).show();
        });
    }
}
