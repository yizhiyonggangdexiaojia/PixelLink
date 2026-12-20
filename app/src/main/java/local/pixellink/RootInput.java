package local.pixellink;

import android.os.*;
import android.view.*;
import java.io.*;
import java.lang.reflect.Method;

public final class RootInput {
    private final Object manager;
    private final Method inject;
    private long down=-1;
    private int x,y;
    private RootInput() throws Exception {
        Class<?> type;
        try{type=Class.forName("android.hardware.input.InputManagerGlobal");}
        catch(ClassNotFoundException e){type=Class.forName("android.hardware.input.InputManager");}
        manager=type.getMethod("getInstance").invoke(null);
        inject=type.getMethod("injectInputEvent",InputEvent.class,int.class);
    }
    private void send(InputEvent e) throws Exception {
        if(!Boolean.TRUE.equals(inject.invoke(manager,e,0)))throw new IOException("Input denied");
    }
    private void touch(int action) throws Exception {
        MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try{send(e);}finally{e.recycle();}
    }
    private void handle(String line) throws Exception {
        if(line.matches("[bhr]")){
            int k=line.equals("b")?KeyEvent.KEYCODE_BACK:line.equals("h")?KeyEvent.KEYCODE_HOME:KeyEvent.KEYCODE_APP_SWITCH;
            long now=SystemClock.uptimeMillis();
            send(new KeyEvent(now,now,0,k,0));
            send(new KeyEvent(now,now,1,k,0));return;
        }
        if(line.equals("c")){
            if(down>=0)touch(MotionEvent.ACTION_CANCEL);
            down=-1;return;
        }
        if(!line.matches("[dmu] [0-9]{1,5} [0-9]{1,5}"))return;
        String[] parts=line.split(" ");
        char a=line.charAt(0);
        if(a=='d'){handle("c");down=SystemClock.uptimeMillis();}
        if(down<0)return;
        x=Integer.parseInt(parts[1]);y=Integer.parseInt(parts[2]);
        touch(a=='d'?0:a=='m'?2:1);
        if(a=='u')down=-1;
    }
    public static void main(String[] args) throws Exception {
        if(android.os.Process.myUid()!=0)return;
        Looper.prepareMainLooper();
        RootInput input=new RootInput();
        BufferedReader r=new BufferedReader(new InputStreamReader(System.in));
        System.out.println("READY");System.out.flush();
        try{String line;while((line=r.readLine())!=null)input.handle(line);}
        finally{input.handle("c");}
    }
}
