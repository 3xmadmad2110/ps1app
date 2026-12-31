package com.github.stenzek.duckstation;
import android.app.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import ir.cafebazaar.poolakey.*;
import ir.cafebazaar.poolakey.config.*;
import ir.cafebazaar.poolakey.request.PurchaseRequest;
import ir.cafebazaar.poolakey.entity.PurchaseInfo;
import kotlin.Unit;
import android.util.Base64;
import org.json.JSONObject;
import java.security.*;
import java.security.spec.*;
import javax.crypto.*;
import javax.crypto.spec.*;

final class Shop448 {
 static final String STORE="MIHNMA0GCSqGSIb3DQEBAQUAA4G7ADCBtwKBrwClKHFvqATB50aUczze45x31Tk6SJtoqEuqlFYn+fv5RAZwftXoPS8fgth3EYMJsGUR1e3LCJ7LPpJhQDNh3hrteQzRKI9d6CTiVuLDY+t47P6OxOkE8Tm9K5WIMvxDK63EROBx3BSRi4tZapXlEjlQgBWmPyCs7Fxxw7x8lOwxpmcQthwZTQfwecL0pByZkjUcGaj+dnhl8DfhjSQA0bZ47KS9tXoTO+uvJ5ejJ38CAwEAAQ==", SERVER="MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAxmMvGq8TTOkLtnfmPoYS8HjAWI8n5w6oTITDA51k8RJVHWxUHLkc0T4O3BMKn6bblJyij3+cqjKk1w7/GnnOqopoHkIAC7zK/P2Z1cwn3wXniPvVPMh9bqV8NjTO1qKMotGDASgUtn0tnCw3gtBchlgfRNCZOtXiWPZUq5mIYJA1LD0+QEpvm07YxlzFsB3MOyp4dB9eAFqa/P+Eb6i1J1v9l+7gx6uXlbwtX3d1M+mHjG5eYff7WwgQAQvjSrJiZyMj7jTYhBZICEY3Ug7lciGa76wsopWbORn/57nKBJECJ6qzs2ohKM1pBkyrjKCeS8koEQqE6wZ1AtH61qOAgykgCocrkn7KuvLBmyKrdT0Zjflw21rllWGzOKehejUsCGiJMubu6XDbL3TXYy4aM0WXTFqU1rY6lEh7QpRirLcIo0WcVTIxu6CBEiH4R+RNQrpthQnr4S8xwsmpb+oSiZCmEPXYyGM8028q6XDNjVGbmHfZdfxqrWNSDrSVNQLDAgMBAAE=";
 static void attach(Activity a,LinearLayout box,TekkenAdCheck s){
  if(!"com.farsipsx.ps1app.tekken_3".equals(a.getPackageName()))return;
  Button b=new Button(a);b.setText("اشتراک ویژه  •  VIP");b.setTextColor(0xffffcd62);b.setBackgroundTintList(null);
  b.setBackground(NetplayUiKit.ripple(a,ArcadeUi.surface(a,0xff442d3f,0xff31273c,14)));
  b.setTypeface(NetplayUiKit.font(a,"Bold"));b.setStateListAnimator(null);
  b.setOnClickListener(v->{
   if(a.isFinishing()||a.isDestroyed())return;
   AlertDialog.Builder d=new AlertDialog.Builder(a).setTitle("اشتراک ویژه تیکن ۳")
    .setMessage((s.boxVip?"اشتراک فعال • زمان آنلاین نامحدود\n":"")+"یک‌ماهه، سه‌ماهه و یک‌ساله • فروش هنوز شروع نشده\n\n"+(s.order.isEmpty()?"برای بررسی وضعیت، زمان آنلاین را تازه کن.":"تست توسعه‌دهنده • ۵ دقیقه بازی آنلاین نامحدود، رایگان"))
    .setNegativeButton("بستن",null);
   if(!s.order.isEmpty()){
    if(!s.boxVip)d.setPositiveButton("تست رایگان",(x,y)->start(s,false));
    d.setNeutralButton("بازیابی",(x,y)->start(s,true));
   }else TekkenAdCheck.sync(a,s.cl);
   d.show();
  });
  box.addView(b,new LinearLayout.LayoutParams(-1,-2));
 }
 static void start(TekkenAdCheck s,boolean restore){
  if(!(s.a instanceof ComponentActivity)||s.paying||!s.cl.isAuthed()||s.order.isEmpty()||!s.user.equals(s.cl.savedUsername()))return;
  new Shop448(s).run(restore);
 }
 final TekkenAdCheck s;
 final ComponentActivity a;
 final String challenge;
 Payment payment;Connection connection;
 boolean done;
 Shop448(TekkenAdCheck state){s=state;a=(ComponentActivity)s.a;challenge=s.order;}
 void finish(String msg){
  a.runOnUiThread(()->{
   if(done)return;done=true;s.paying=false;
   s.button.removeCallbacks(timeout);
   if(connection!=null)try{connection.disconnect();}catch(Exception ignored){}
   if(!a.isDestroyed()&&!a.isFinishing())Toast.makeText(a,msg,Toast.LENGTH_LONG).show();
  });
 }
 final Runnable timeout=()->finish("پاسخی از بازار نرسید. دوباره بازیابی کن.");
 void run(boolean restore){
  s.paying=true;s.button.postDelayed(timeout,120000);
  try{
   payment=new Payment(a.getApplicationContext(),new PaymentConfiguration(new SecurityCheck.Enable(STORE)));
   connection=payment.connect(c->{
    c.connectionFailed(e->{finish("اتصال به بازار برقرار نشد");return Unit.INSTANCE;});
    c.connectionSucceed(()->{a.runOnUiThread(()->launch(restore));return Unit.INSTANCE;});
    return Unit.INSTANCE;
   });
  }catch(Exception e){finish("بازار را نصب یا به‌روز کن.");}
 }
 void launch(boolean restore){
  if(done||a.isDestroyed()||a.isFinishing()||!s.user.equals(s.cl.savedUsername())){finish("دوباره وارد حساب شو.");return;}
  try{
   if(restore)payment.getSubscribedProducts(c->{
    c.querySucceed(list->{
     PurchaseInfo best=null;
     for(PurchaseInfo i:list)if("test".equals(i.getProductId())&&challenge.equals(i.getPayload())&&(best==null||i.getPurchaseTime()>best.getPurchaseTime()))best=i;
     if(best==null)finish("اشتراک آزمایشی برای این حساب پیدا نشد.");else submit(best);
     return Unit.INSTANCE;
    });
    c.queryFailed(e->{finish("بازیابی از بازار ممکن نشد.");return Unit.INSTANCE;});return Unit.INSTANCE;
   });
   else payment.subscribeProduct(a.getActivityResultRegistry(),new PurchaseRequest("test",challenge,null),c->{
    c.purchaseSucceed(i->{submit(i);return Unit.INSTANCE;});
    c.purchaseCanceled(()->{finish("درخواست لغو شد.");return Unit.INSTANCE;});
    c.purchaseFailed(e->{finish("درخواست انجام نشد. اگر اشتراک داری بازیابی کن.");return Unit.INSTANCE;});
    c.failedToBeginFlow(e->{finish("صفحه بازار باز نشد.");return Unit.INSTANCE;});return Unit.INSTANCE;
   });
  }catch(Exception e){finish("خطا در اجرای بازار");}
 }
 static String enc(byte[] b){return Base64.encodeToString(b,Base64.NO_WRAP);}
 void submit(PurchaseInfo info){
  if(done)return;
  try{
   if(!s.cl.isAuthed()||!s.user.equals(s.cl.savedUsername())||!challenge.equals(info.getPayload())){finish("برای بازیابی وارد حساب اصلی شو.");return;}
   byte[] key=new byte[32],iv=new byte[12];SecureRandom rng=new SecureRandom();rng.nextBytes(key);rng.nextBytes(iv);
   Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
   aes.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
   byte[] body=aes.doFinal(new JSONObject().put("Raw",info.getOriginalJson()).put("Sig",info.getDataSignature()).toString().getBytes("UTF-8"));
   Cipher rsa=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
   rsa.init(Cipher.ENCRYPT_MODE,KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.decode(SERVER,0))),new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT));
   s.cl.send(new JSONObject().put("op","sub449").put("k",enc(rsa.doFinal(key))).put("iv",enc(iv)).put("body",enc(body)));
   finish("رسید برای بررسی ارسال شد. اگر پاسخ نگرفتی بازیابی کن.");
  }catch(Exception e){finish("ارسال امن رسید ممکن نشد. دوباره بازیابی کن.");}
 }
}
