package com.github.stenzek.duckstation;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.widget.ImageView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.lang.ref.WeakReference;

final class LobbyFeed {
    private static final ExecutorService catalog=Executors.newSingleThreadExecutor();
    private static final ExecutorService pictures=Executors.newFixedThreadPool(3);
    private static final Handler ui=new Handler(Looper.getMainLooper());
    private static final String STORE="https://cafebazaar.ir/app/";
    private final String base;
    private final File cache;
    private volatile boolean stopped;
    private final GameCatalog screen;
    LobbyFeed(Context c,GameCatalog screen){
        this.screen=screen;
        String site=SiteConfig.siteUrl(c).replaceAll("/+$","");
        base=site.startsWith("https://")?site:"https://farsipsx.newmshop.ir";
        cache=new File(c.getCacheDir(),"lobby-v1");
    }
    static String[][] parse(byte[] raw) throws Exception {
        JSONArray array=new JSONArray(new String(raw,StandardCharsets.UTF_8));
        Map<String,String[]> rows=new LinkedHashMap<>();
        for(int i=0;i<array.length() && rows.size()<1000;i++){
            JSONObject row=array.optJSONObject(i);
            if(row==null)continue;
            String id=row.optString("slug","");
            if(!id.matches("[a-z0-9][a-z0-9_]{0,95}") || rows.containsKey(id))continue;
            String name=row.optString("nameFa","").trim();
            if(name.isEmpty() || name.equals("null"))name=row.optString("name","").trim();
            if(name.isEmpty() || name.equals("null"))name=id;
            String url=row.optString("bazaarUrl","").trim();
            if(!url.matches("https://cafebazaar[.]ir/app/[a-zA-Z0-9_.]+([/?#].*)?"))
                url=STORE+"com.farsipsx.ps1app."+id;
            rows.put(id,new String[]{id,name,url});
        }
        if(rows.isEmpty())throw new IOException("No valid titles");
        return rows.values().toArray(new String[0][]);
    }
    private static byte[] read(InputStream in,int max)throws IOException{
        try(InputStream source=in; ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];
            for(int n;(n=source.read(buf))!=-1;){
                if(out.size()+n>max)throw new IOException("Oversized response");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
    private byte[] get(String path)throws IOException{
        HttpURLConnection conn=(HttpURLConnection)new URL(base+path).openConnection();
        try{
            conn.setConnectTimeout(6000);conn.setReadTimeout(9000);
            conn.setUseCaches(false);
            if(conn.getResponseCode()!=200)throw new IOException("HTTP "+conn.getResponseCode());
            return read(conn.getInputStream(),8<<20);
        }finally{conn.disconnect();}
    }
    private void save(File file,byte[] bytes){
        cache.mkdirs();
        AtomicFile a=new AtomicFile(file);
        FileOutputStream out=null;
        try{
            out=a.startWrite();out.write(bytes);a.finishWrite(out);
        }catch(IOException e){if(out!=null)a.failWrite(out);}
    }
    void start(){stopped=false;refresh(true);}
    void stop(){stopped=true;ui.removeCallbacks(tick);}
    private final Runnable tick=()->refresh(false);
    private void deliver(String[][] data){
        ui.post(()->{if(!stopped)screen.apply(data);});
    }
    private void refresh(boolean first){
        catalog.execute(()->{
            File file=new File(cache,"published.json");
            if(first && file.exists())try{
                deliver(parse(read(new FileInputStream(file),8<<20)));
            }catch(Exception ignored){}
            if(stopped)return;
            try{
                byte[] raw=get("/api/games");
                String[][] data=parse(raw);
                deliver(data);
                if(!file.exists() || !Arrays.equals(raw,read(new FileInputStream(file),8<<20)))save(file,raw);
            }catch(Exception e){android.util.Log.w("LobbyFeed","Catalog unavailable",e);}
            ui.post(()->{if(!stopped)ui.postDelayed(tick,60000);});
        });
    }
    private static Bitmap decode(byte[] bytes){
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        if(opts.outWidth<1 || opts.outHeight<1 || Math.max(opts.outWidth,opts.outHeight)>16384)return null;
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=1;
        while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>320)opts.inSampleSize*=2;
        return BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
    }
    private final Map<String,Long> fresh=new HashMap<>();
    private final Set<String> loading=java.util.Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    void picture(ImageView image,String id){
        if(!id.matches("[a-z0-9][a-z0-9_]{0,95}"))return;
        Long until=fresh.get(id);
        if(image.getTag()==this && until!=null && until>System.currentTimeMillis())return;
        WeakReference<ImageView> ref=new WeakReference<>(image);
        pictures.execute(()->{
            if(stopped || ref.get()==null)return;
            File file=new File(cache,id+".thumb");
            Bitmap cached=null;
            if(file.exists())try{
                cached=decode(read(new FileInputStream(file),1<<20));
            }catch(IOException ignored){}
            if(cached!=null){
                show(ref,cached,id,file.lastModified());
                if(System.currentTimeMillis()-file.lastModified()<21600000)return;
            }
            if(!loading.add(id))return;
            try{
                Bitmap bmp=decode(get("/cover/"+id));
                if(bmp==null)return;
                show(ref,bmp,id,System.currentTimeMillis());
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                if(bmp.compress(Bitmap.CompressFormat.JPEG,90,out))save(file,out.toByteArray());
            }catch(IOException ignored){}finally{loading.remove(id);}
        });
    }
    private void show(WeakReference<ImageView> ref,Bitmap bitmap,String id,long stamp){
        ui.post(()->{ImageView v=ref.get();if(!stopped && v!=null){v.setImageBitmap(bitmap);v.setTag(this);fresh.put(id,stamp+21600000);}});
    }
}
