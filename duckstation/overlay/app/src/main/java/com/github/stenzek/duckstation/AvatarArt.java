package com.github.stenzek.duckstation;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.widget.TextView;

/** Wire tokens are shared with older clients. Portraits are rendered once per process. */
final class AvatarArt {
    private static final int K=0xff12122c,W=0xfffcf6ed;
    private static final int[] TINT={0x43e9ed,0xffd943,0xffb86e,0xff5736,0x6ddcfe,0xe7f0ff,0xd3ff4a,0xa7adff,0xabc8ff,0xfaf3ed,0xffb254,0x74f7be,0x65ceff,0xfbf6dd,0xff7944,0xc6fc5c,0x7cef79,0xde92ff,0xff7dad,0xffb543};
    private static final int[] ACC={0x735aff,0x4245ed,0xfa443e,0xffcc46,0x4168f4,0xfc7253,0x58954a,0x8a48ec,0x665bef,0xfb4774,0xd93a63,0x04a89f,0x2474ec,0xff5056,0xab2349,0x822bfd,0x00867b,0x6724ce,0x9536d0,0xd55d22};
    private static final Bitmap[] cache=new Bitmap[20];
    static int index(String key){
        for(int i=1;i<ArcadeAvatar.VALUES.length;i++)if(ArcadeAvatar.VALUES[i].equals(key))return i-1;
        return -1;
    }
    static synchronized Bitmap get(String key){
        int i=index(key);if(i<0)return null;
        if(cache[i]==null){
            Bitmap img=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(img);canvas.scale(1.5f,1.5f);
            new AvatarArt(canvas,i).portrait(i);
            cache[i]=img;
        }
        return cache[i];
    }
    static void bind(TextView v,String key,int dp){
        Bitmap b=get(key);
        if(b==null){v.setText(key);return;}
        int size=NetplayUiKit.dpI(v.getContext(),dp);
        BitmapDrawable d=new BitmapDrawable(v.getResources(),b);d.setBounds(0,0,size,size);
        SpannableString span=new SpannableString("\ufffc");
        span.setSpan(new ImageSpan(d,ImageSpan.ALIGN_BOTTOM),0,1,33);
        v.setIncludeFontPadding(false);v.setText(span);
    }
    private static final Paint filter=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private static final RectF bounds=new RectF();
    static boolean draw(Canvas c,String key,float x,float y,float radius){
        Bitmap img=get(key);if(img==null)return false;
        bounds.set(x-radius,y-radius,x+radius,y+radius);
        c.drawBitmap(img,null,bounds,filter);return true;
    }
    final Canvas c;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final int a,b;
    AvatarArt(Canvas canvas,int i){c=canvas;a=TINT[i]|0xff000000;b=ACC[i]|0xff000000;}
    void poly(int color,float... q){
        Path path=new Path();path.moveTo(q[0],q[1]);
        for(int i=2;i<q.length;i+=2)path.lineTo(q[i],q[i+1]);
        path.close();p.setColor(color);c.drawPath(path,p);
    }
    void dot(int color,float x,float y,float r){p.setColor(color);c.drawCircle(x,y,r,p);}
    void box(int color,float x,float y,float x2,float y2,float r){p.setColor(color);c.drawRoundRect(x,y,x2,y2,r,r,p);}
    void pair(Runnable half){half.run();c.save();c.scale(-1,1,64,64);half.run();c.restore();}
    void eye(float x,float y,float r){dot(K,x,y,r);dot(W,x-2,y-3,r*.31f);}
    void ears(){pair(()->{poly(K,19,20,56,36,26,71);poly(a,25,28,51,40,29,59);poly(b,30,35,43,44,33,52);});}
    void maw(){poly(K,55,80,73,80,64,89);poly(K,64,86,76,91,70,94,64,92,58,94,52,91);}
    void portrait(int i){
        dot(b,64,64,63);
        p.setShader(new LinearGradient(22,10,90,120,b,K,Shader.TileMode.CLAMP));
        dot(W,64,64,60);p.setShader(null);
        Path clip=new Path();clip.addCircle(64,64,60,Path.Direction.CW);c.clipPath(clip);
        for(int j=0;j<4;j++)poly(0x30ffffff,-5,39+j*17,124,1+j*17,124,6+j*17,-5,44+j*17);
        dot(K,64,137,43);dot(b,64,141,42);poly(K,39,104,64,114,89,104,74,128,54,128);
        if(i<8){
            if(i==3){
                poly(K,22,72,20,36,37,49,48,12,61,34,82,5,84,41,106,23,102,75);
                poly(a,26,65,26,47,39,55,49,22,60,43,78,17,80,50,100,36,94,76);
                poly(b,43,59,50,37,57,53,73,29,72,61);
            }
            if(i==0||i==5)pair(()->{box(K,11,53,32,88,8);box(b,15,58,30,82,5);box(W,17,60,21,70,2);});
            box(K,19,26+(i==3?22:0),109,109,32);
            box(a,24,30+(i==3?22:0),104,104,29);
            if(i==0){box(K,60,13,68,35,2);dot(K,64,15,9);dot(b,64,15,6);box(W,41,36,62,41,3);}
            if(i==4)ears();
            if(i==2||i==7){
                pair(()->{poly(K,64,13,17,34,22,87,39,62,64,51);poly(a,64,19,23,37,27,66,64,48);poly(b,59,24,30,40,32,53,44,45);});
                if(i==2)poly(K,42,20,59,1,89,2,79,14,65,35);
                poly(b,64,10,76,30,64,53,52,30);
            }
            box(K,29,52,99,87,17);
            if(i==5){
                box(0xff382566,33,55,95,83,15);dot(b,74,69,10);dot(0xffffca70,74,69,6);
                poly(W,40,62,60,58,43,69);dot(W,54,73,2);box(K,53,91,75,98,3);
            }else if(i==6){
                dot(b,64,70,16);dot(K,64,70,12);dot(a,64,70,6);
                box(a,36,68,54,72,2);box(a,74,68,92,72,2);box(a,62,50,66,60,2);
                poly(K,29,49,43,24,74,16,101,40,99,48);poly(a,41,43,49,30,74,21,90,37);
            }else{
                pair(()->{if(i==0)box(a,40,61,50,78,5);else poly(i==3?b:a,35,61,58,68,55,76,40,73);});
                if(i==1){poly(K,67,5,44,44,59,44,49,62,87,25,70,25,78,6);poly(a,68,12,51,39,65,39,60,49,80,29,66,29);}
                if(i==4){pair(()->{poly(K,22,47,45,52,25,57);poly(K,23,82,44,86,34,92);});maw();}
                else if(i==2||i==7){poly(K,64,50,75,91,64,111,53,91);poly(a,64,56,69,89,64,96,59,89);}
                else if(i==3)poly(K,34,82,94,82,82,105,64,114,46,104);
                else for(int k=-1;k<=1;k++)box(K,61+10*k,90,67+10*k,99,3);
            }
        }else{
            if(i==8||i==10||i==14||i==18)ears();
            if(i==9||i==19)pair(()->{dot(K,32,40,17);dot(b,32,40,8);});
            if(i==11)pair(()->{poly(K,12,13,56,38,29,58);poly(0xffffdd80,20,21,52,40,34,48);});
            if(i==12)poly(K,42,46,71,4,78,48);
            if(i==17)pair(()->{poly(K,19,68,10,7,59,49);poly(a,27,51,18,22,46,48);});
            if(i==19)for(int k=0;k<12;k++){float x=64+40*(float)Math.cos(k*.524),y=67+39*(float)Math.sin(k*.524);dot(K,x,y,16);dot(b,x,y,12);}
            dot(K,64,67,45);dot(i==17?0xff422559:a,64,67,40);
            if(i==8||i==14||i==18){
                pair(()->{poly(W,25,59,51,78,64,68,64,103,41,96);poly(K,32,52,56,63,52,69,40,66);
                    if(i==18){poly(b,18,78,47,73,47,78);poly(b,21,88,46,81,47,85);}});
                if(i==8)poly(b,43,33,64,24,85,33,64,68);
                if(i==14)poly(W,64,36,70,46,64,56,58,46);
                maw();
            }else if(i==9||i==10||i==16){
                pair(()->{float y=i==16?44:61;dot(K,42,y,19);dot(i==10?W:i==16?a:0xff383048,42,y,15);eye(42,y,10);});
                if(i==9)maw();
                if(i==10){poly(K,50,73,78,73,64,95);poly(b,57,77,71,77,64,88);pair(()->poly(K,16,30,64,44,63,55,30,43));}
                if(i==16){box(K,37,76,91,87,6);box(0xffff6c83,57,81,77,95,6);}
            }else if(i==11||i==12||i==17){
                pair(()->{poly(K,29,49,58,59,51,70,36,68);poly(i==17?a:W,34,55,52,61,46,65,38,63);});
                poly(K,33,72,64,78,95,72,81,95,64,101,47,95);
                pair(()->{poly(W,40,76,51,78,48,90);poly(W,52,78,62,80,57,86);});
                if(i==11){poly(b,47,31,64,8,81,31,64,50);pair(()->dot(K,58,69,3));}
                if(i==12)pair(()->poly(W,18,62,37,89,54,104,27,93));
            }else if(i==13){
                dot(K,46,65,13);dot(K,82,65,14);box(K,78,40,84,65,2);
                poly(K,64,74,70,83,58,83);
                for(int k=-1;k<=1;k++)box(K,62+10*k,91,66+10*k,105,2);
                poly(K,15,51,28,22,65,13,99,25,113,57);poly(b,22,46,32,26,66,18,97,29,107,52);dot(W,49,34,7);
            }else if(i==15){
                pair(()->{poly(K,27,49,46,53,60,75,43,74,32,64);dot(W,39,58,3);});
                box(K,55,88,73,92,2);pair(()->dot(b,56,38,3));
            }else{
                pair(()->{eye(46,63,7);dot(W,53,86,11);});maw();
                poly(K,29,12,49,23,64,2,79,23,99,12,91,44,37,44);
                poly(a,36,20,51,29,64,10,77,29,92,20,87,39,41,39);dot(b,64,29,5);
            }
        }
        poly(0x15000025,64,1,127,1,127,127,64,127);
        poly(W,15,77,18,84,25,87,18,89,15,96,13,89,6,87,13,84);
    }
}
