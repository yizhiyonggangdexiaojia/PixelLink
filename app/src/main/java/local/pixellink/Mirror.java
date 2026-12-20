package local.pixellink;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;

import android.os.*;
import android.view.*;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;

public class Mirror extends Service {
    static volatile String status="等待连接";
    static volatile boolean running,streaming,stopping;
    final Handler main=new Handler(Looper.getMainLooper());
    volatile boolean stopped;
    volatile Thread worker;
    volatile long lastReply;
    final Runnable watchdog=new Runnable(){
        @Override public void run(){
            if(stopped)return;
            if(lastReply!=0 && SystemClock.elapsedRealtime()-lastReply>11000){
                status="连接失败 · 接收端长时间无响应";shutdown();return;
            }
            if(!getSystemService(PowerManager.class).isInteractive()||getSystemService(KeyguardManager.class).isKeyguardLocked()){
                shutdown();return;
            }
            main.postDelayed(this,1000);
        }
    };
    volatile Socket transport;
    volatile SSLSocket socket;
    volatile Point size;
    volatile java.lang.Process helper;
    volatile boolean requestFrame;
    DataOutputStream out;
    RootSession root;
    boolean control;
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||"stop".equals(i.getAction())){shutdown();stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        running=true;stopping=false;status="正在连接 "+i.getStringExtra("ip");
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("mirror","投屏",NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop=PendingIntent.getService(this,0,new Intent(this,Mirror.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(1,new Notification.Builder(this,"mirror").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("PixelLink 正在共享屏幕").setContentText(i.getStringExtra("ip")+" · 点此停止")
            .setContentIntent(stop).setOngoing(true).build());
        worker=new Thread(()->runSession(i),"PixelLink");
        worker.start();
        main.post(watchdog);
        return START_NOT_STICKY;
    }
    synchronized void shutdown(){
        if(stopped)return;
        stopped=true;
        main.removeCallbacks(watchdog);
        if(worker==null)return;
        stopping=true;streaming=false;
        if(worker!=Thread.currentThread())worker.interrupt();
        new Thread(()->{
            // Closing a TLS stream can wait for a blocked TLS writer. Interrupt TCP first.
            Socket raw=transport;
            if(raw!=null){
                try{raw.shutdownOutput();}catch(IOException ignored){}
                try{raw.shutdownInput();}catch(IOException ignored){}
                try{raw.close();}catch(IOException ignored){}
            }
            java.lang.Process h=helper;
            if(h!=null){
                try{h.getOutputStream().close();}catch(IOException ignored){}
                try{h.getInputStream().close();}catch(IOException ignored){}
            }
            try{if(socket!=null)socket.close();}catch(IOException ignored){}
        },"PixelLink-Stop").start();
    }
    @Override public void onDestroy(){shutdown();super.onDestroy();}
    private Socket connect(String ip,String code)throws Exception{
        SSLContext tls=SSLContext.getInstance("TLS");
        KeyStore trust=KeyStore.getInstance(KeyStore.getDefaultType());
        trust.load(null);
        try(InputStream in=getResources().openRawResource(R.raw.cert)){
            X509Certificate cert=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
            cert.checkValidity();
            trust.setCertificateEntry("desktop",cert);
        }
        TrustManagerFactory tmf=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trust);
        tls.init(null,tmf.getTrustManagers(),null);
        Endpoint endpoint=Endpoint.parse(ip);
        Socket raw=new Socket();
        transport=raw;
        if(stopped){raw.close();throw new InterruptedIOException();}
        raw.connect(new InetSocketAddress(endpoint.host,endpoint.port),5000);
        raw.setTcpNoDelay(true);
        SSLSocket s=(SSLSocket)tls.getSocketFactory().createSocket(raw,endpoint.host,endpoint.port,true);
        socket=s;
        s.setSoTimeout(6000);s.startHandshake();
        if(!trust.getCertificate("desktop").equals(s.getSession().getPeerCertificates()[0]))
            throw new SSLHandshakeException("电脑证书不匹配");
        out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream(),65536));
        out.writeBytes("PL01"+code);out.flush();
        if(s.getInputStream().read()!='O'||s.getInputStream().read()!='K')throw new IOException("配对失败，请检查配对码");
        lastReply=SystemClock.elapsedRealtime();
        s.setSoTimeout(12000);
        return s;
    }
    private void runSession(Intent i){
        try{
            control=i.getBooleanExtra("control",false);
            if(stopped)return;
            Socket s=connect(i.getStringExtra("ip"),i.getStringExtra("code"));
            if(stopped)return;
            status="正在启动 Root 服务";
            new Thread(()->receive(s),"PixelLink-Input").start();
            packet(2,status.getBytes());
            if(control){
                root=new RootSession();root.open(this);
            }
            if(!stopped)encode();
        }catch(Exception e){
            if(!stopped){
                String reason=e instanceof UnknownHostException?"域名无法解析，请检查地址":
                        e instanceof SSLHandshakeException?"服务器证书不匹配，请检查接收端":
                        e instanceof SocketTimeoutException?"网络超时，请检查服务器和 Wi-Fi":
                        e instanceof ConnectException?"无法连接，请检查地址、端口和接收端":
                        e.getMessage();
                status="连接失败 · "+reason;
                android.util.Log.w("PixelLink",status);
            }
        }finally{
            shutdown();
            Thread.interrupted();
            if(root!=null)root.close();
            endHelper();
            android.util.Log.i("PixelLink","Session released");
            main.post(()->{
                if(!status.startsWith("连接失败"))status="共享已结束";
                streaming=false;stopping=false;running=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
            });
        }
    }
    void receive(Socket s){
        try{
            BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream()));
            while(!stopped){
                String line=r.readLine();if(line==null)break;
                lastReply=SystemClock.elapsedRealtime();
                if(line.equals("ping"))continue;
                if(line.equals("sync")){requestFrame=true;continue;}
                Point p=size;
                if(!control||p==null||!line.matches("[dmu] [0-9]{1,5} [0-9]{1,5}|[bhrc]"))continue;
                if(getSystemService(KeyguardManager.class).isKeyguardLocked())break;
                char a=line.charAt(0);
                String[] parts=line.split(" ");
                int x=parts.length==3?Math.round((p.x-1)*Math.min(1,Integer.parseInt(parts[1])/10000f)):0;
                int y=parts.length==3?Math.round((p.y-1)*Math.min(1,Integer.parseInt(parts[2])/10000f)):0;
                root.send(a,x,y);
            }
        }catch(IOException e){if(!stopped)android.util.Log.w("PixelLink",e.toString());}
        finally{shutdown();}
    }
    Point dimensions(){
        Point p=new Point();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p);
        return p;
    }
    void endHelper(){
        java.lang.Process h=helper;
        helper=null;
        if(h!=null){
            try{
                h.getOutputStream().close();
                h.getInputStream().close();
                if(!h.waitFor(1,java.util.concurrent.TimeUnit.SECONDS))h.destroy();
            }catch(Exception e){h.destroy();}
        }
    }
    void packet(int kind,byte[] b)throws IOException{
        out.writeByte(kind);out.writeInt(b.length);out.write(b);out.flush();
    }
    void encode()throws Exception{
        String apk=getApplicationInfo().sourceDir;
        if(!apk.matches("/[A-Za-z0-9_./=~+-]+"))throw new IOException("APK 路径异常");
        DataInputStream pipe=null;
        Point last=null;
        long check=0,heartbeat=0,started=0;
        while(!stopped){
            long now=SystemClock.elapsedRealtime();
            if(now>=check){
                check=now+250;
                if(!getSystemService(PowerManager.class).isInteractive()||getSystemService(KeyguardManager.class).isKeyguardLocked())break;
                Point p=dimensions();
                if(!p.equals(last)){
                    size=null;
                    if(root!=null)root.send('c',0,0);
                    endHelper();
                    last=p;
                    helper=new ProcessBuilder("su","-c","CLASSPATH="+apk+" /system/bin/app_process /system/bin local.pixellink.RootDisplay "+p.x+" "+p.y)
                        .redirectError(java.lang.ProcessBuilder.Redirect.INHERIT).start();
                    pipe=new DataInputStream(new BufferedInputStream(helper.getInputStream(),65536));
                    started=now;
                }
            }
            if(now>=heartbeat){packet(2,status.getBytes());heartbeat=now+3000;}
            if(requestFrame){requestFrame=false;helper.getOutputStream().write(1);helper.getOutputStream().flush();}
            if(pipe.available()==0){
                if(root!=null&&!root.alive())throw new IOException("Root 输入服务已停止");
                if(!helper.isAlive())throw new IOException("root 显示服务未启动，请检查 su");
                if(size==null&&now-started>12000)throw new IOException("root 显示服务超时");
                Thread.sleep(4);continue;
            }
            int kind=pipe.readUnsignedByte(),len=pipe.readInt();
            if(kind>3||len<0||len>8*1024*1024)throw new IOException("显示服务数据异常");
            byte[] data=new byte[len];pipe.readFully(data);
            if(kind==3)throw new IOException(new String(data));
            if(kind==2){
                status=(control?"Root 控制":"仅投屏")+" · "+new String(data);
                android.util.Log.i("PixelLink","Display "+status+" "+last);
                data=status.getBytes();
            }else if(kind==1){size=last;streaming=true;}
            packet(kind,data);
        }
    }
}
