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

public final class RootDisplay {
    static volatile boolean stopped,requestFrame;
    static MediaCodec codec;
    static Surface surface;
    static IBinder display;
    static VirtualDisplay mirror;
    static final DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out),65536));
    static Object call(String name,Class<?>[] types,Object... args)throws Exception{
        return Class.forName("android.view.SurfaceControl").getMethod(name,types).invoke(null,args);
    }
    static void attach(Point source,int w,int h)throws Exception{
        try{
            java.lang.reflect.Method create=DisplayManager.class.getDeclaredMethod("createVirtualDisplay",
                String.class,int.class,int.class,int.class,Surface.class);
            mirror=(VirtualDisplay)create.invoke(null,"PixelLink",w,h,Display.DEFAULT_DISPLAY,surface);
            if(mirror!=null)return;
        }catch(ReflectiveOperationException e){
            android.util.Log.w("PixelLink","DisplayManager unavailable",e);
        }
        display=(IBinder)call("createDisplay",new Class[]{String.class,boolean.class},"PixelLink",false);
        if(display==null)throw new IOException("SurfaceControl createDisplay failed");
        call("openTransaction",new Class[]{});
        try{
            Rect bounds=new Rect(0,0,w,h);
            call("setDisplaySurface",new Class[]{IBinder.class,Surface.class},display,surface);
            call("setDisplayProjection",new Class[]{IBinder.class,int.class,Rect.class,Rect.class},display,0,new Rect(0,0,source.x,source.y),bounds);
            call("setDisplayLayerStack",new Class[]{IBinder.class,int.class},display,0);
        }finally{call("closeTransaction",new Class[]{});}
    }
    public static void main(String[] args)throws Exception{
        if(android.os.Process.myUid()!=0||args.length!=2)return;
        Looper.prepareMainLooper();
        new Thread(()->{
            try{int b;while((b=System.in.read())>=0)if(b==1)requestFrame=true;}
            catch(IOException ignored){}
            finally{stopped=true;}
        }).start();
        try{
            configure(new Point(Integer.parseInt(args[0]),Integer.parseInt(args[1])));
            encode();
        }catch(Throwable t){
            if(!stopped && !(t instanceof IOException && t.toString().contains("EPIPE"))){
                android.util.Log.e("PixelLink","Display",t);
                packet(3,t.toString().getBytes());
            }
        }finally{
            if(mirror!=null)mirror.release();
            if(display!=null)call("destroyDisplay",new Class[]{IBinder.class},display);
            releaseCodec();
            System.exit(0);
        }
    }
    static void releaseCodec(){
        if(codec!=null){codec.release();codec=null;}
        if(surface!=null){surface.release();surface=null;}
    }
    static void configure(Point p)throws Exception{
        MediaCodecInfo[] codecs=new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
        int previous=0;
        for(int cap:new int[]{Integer.MAX_VALUE,1920,1600,1280,960}){
            int edge=Math.min(Math.max(p.x,p.y),cap);
            if(edge==previous)continue;
            previous=edge;
            for(MediaCodecInfo info:codecs){
                if(!info.isEncoder()||!info.isHardwareAccelerated()||
                   !java.util.Arrays.asList(info.getSupportedTypes()).contains("video/avc"))continue;
                try{
                    MediaCodecInfo.VideoCapabilities limits=info.getCapabilitiesForType("video/avc").getVideoCapabilities();
                    Point target=VideoSize.fit(p.x,p.y,edge,limits.getWidthAlignment(),limits.getHeightAlignment());
                    int w=target.x,h=target.y;
                    if(!limits.isSizeSupported(w,h))continue;
                    MediaFormat f=MediaFormat.createVideoFormat("video/avc",w,h);
                    f.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                    f.setInteger(MediaFormat.KEY_BIT_RATE,limits.getBitrateRange().clamp(Math.min(8000000,Math.max(2000000,w*h*3))));
                    f.setInteger(MediaFormat.KEY_FRAME_RATE,30);
                    f.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER,30);
                    f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
                    f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER,500000);
                    f.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
                    codec=MediaCodec.createByCodecName(info.getName());
                    codec.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
                    surface=codec.createInputSurface();codec.start();
                    attach(p,w,h);
                    packet(2,codec.getName().getBytes());
                    return;
                }catch(IOException|IllegalArgumentException|IllegalStateException e){
                    android.util.Log.w("PixelLink",info.getName()+" "+edge,e);
                    if(mirror!=null||display!=null)throw e;
                    releaseCodec();
                }
            }
        }
        throw new IOException("设备没有可用的 H.264 硬件编码器");
    }
    static void packet(int kind,byte[] b)throws IOException{
        out.writeByte(kind);out.writeInt(b.length);out.write(b);out.flush();
    }
    static void encode()throws Exception{
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        byte[] config=new byte[0];
        while(!stopped){
            if(requestFrame){
                requestFrame=false;
                Bundle options=new Bundle();
                options.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);
                codec.setParameters(options);
            }
            int idx=codec.dequeueOutputBuffer(info,50000);
            if(idx<0)continue;
            try{
                ByteBuffer buf=codec.getOutputBuffer(idx);
                if(buf==null||info.size==0)continue;
                buf.position(info.offset);buf.limit(info.offset+info.size);
                if((info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0){
                    config=new byte[info.size];buf.get(config);continue;
                }
                boolean key=(info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0;
                int prefix=key?config.length:0;
                byte[] frame=new byte[prefix+info.size];
                if(key)System.arraycopy(config,0,frame,0,prefix);
                buf.get(frame,prefix,info.size);packet(key?1:0,frame);
            }finally{codec.releaseOutputBuffer(idx,false);}
        }
    }
}
