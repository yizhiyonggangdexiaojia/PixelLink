package local.pixellink;

import android.content.Context;
import java.io.*;
import java.util.concurrent.TimeUnit;

final class RootSession implements AutoCloseable {
    private Process process;
    private OutputStream pipe;
    void open(Context context) throws Exception {
        String path=context.getApplicationInfo().sourceDir;
        if(!path.matches("/[A-Za-z0-9_./=~+-]+"))throw new IOException("APK 路径异常");
        try{
            process=new ProcessBuilder("su","-c","CLASSPATH="+path+" /system/bin/app_process /system/bin local.pixellink.RootInput")
                .redirectErrorStream(true).start();
            pipe=process.getOutputStream();
            BufferedReader r=new BufferedReader(new InputStreamReader(process.getInputStream()));
            long until=android.os.SystemClock.elapsedRealtime()+20000;
            while(android.os.SystemClock.elapsedRealtime()<until){
                if(r.ready()){
                    String line=r.readLine();
                    if("READY".equals(line)){
                        android.util.Log.i("PixelLink","su input ready");
                        return;
                    }
                    if(line==null)break;
                    android.util.Log.w("PixelLink","root: "+line);
                }else if(!process.isAlive())break;
                else Thread.sleep(50);
            }
            throw new IOException("请检查 root 授权");
        }catch(IOException e){
            close();
            android.util.Log.w("PixelLink",e.toString());
            throw new IOException("应用无法启动 su，请检查 root 授权",e);
        }
    }
    boolean alive(){return process!=null&&process.isAlive();}
    synchronized void send(char a,int x,int y)throws IOException{
        String s=("dmu".indexOf(a)>=0?a+" "+x+" "+y:String.valueOf(a))+"\n";
        pipe.write(s.getBytes());pipe.flush();
    }
    public synchronized void close(){
        if(process==null)return;
        try{pipe.close();if(!process.waitFor(500,TimeUnit.MILLISECONDS))process.destroy();}
        catch(Exception e){process.destroy();}
        process=null;
    }
}
