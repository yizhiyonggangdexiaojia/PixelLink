package local.pixellink;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

public class Main extends Activity {
    static final int BG=0xff101418, CARD=0xff1c232a, DARK=0xff11191e, MINT=0xff83eed2,
        TEXT=0xffeff4f5, MUTED=0xffa1b1b9, RED=0xffffaaa3;
    EditText host, port, code;
    TextView status, detail;
    Button start, stop, save, test;
    Switch control, boot;
    LinearLayout settings;
    boolean pending, testing, seenRunning;
    long pendingSince;
    SharedPreferences prefs;
    final Handler handler=new Handler(Looper.getMainLooper());
    final Runnable refresh=new Runnable(){
        public void run(){
            render();
            handler.postDelayed(this,300);
        }
    };
    void render(){
        boolean busy=Mirror.running;
        status.setText(Mirror.streaming?"正在共享":busy?"正在连接":testing?"正在检查":"设备待机");
        status.setTextColor(busy?MINT:TEXT);
        detail.setText(Mirror.status);
        detail.setTextColor(Mirror.status.startsWith("连接失败")?RED:MUTED);
        if(pending&&!busy&&SystemClock.elapsedRealtime()-pendingSince>700)pending=false;
        if(busy)seenRunning=true;
        else if(seenRunning){seenRunning=false;pending=false;}
        if(pending&&Mirror.streaming&&!Mirror.stopping){pending=false;moveTaskToBack(true);}
        settings.setVisibility(busy?View.GONE:View.VISIBLE);
        stop.setVisibility(busy?View.VISIBLE:View.GONE);
        stop.setText(Mirror.stopping?"正在结束…":Mirror.streaming?"停止共享":"取消连接");
        stop.setEnabled(!Mirror.stopping);
        start.setEnabled(!busy&&!testing&&!pending);
        test.setEnabled(!busy&&!testing);
    }
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    <T extends View> T add(LinearLayout parent,T v,int margin,int height){
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,height<0?-2:dp(height));
        params.topMargin=dp(margin);parent.addView(v,params);return v;
    }
    TextView label(LinearLayout parent,String value,int size,int color,int margin){
        TextView v=add(parent,new TextView(this),margin,-1);
        v.setTextSize(size);v.setTextColor(color);v.setText(value);v.setLineSpacing(dp(2),1f);return v;
    }
    Button button(LinearLayout parent,String title,int color,int ink,int height){
        Button b=add(parent,new Button(this),12,height);
        b.setAllCaps(false);b.setText(title);b.setTextSize(15);b.setTextColor(ink);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x44ffffff),bg(color,14),null));
        return b;
    }
    EditText field(LinearLayout parent,String hint,int type){
        EditText v=add(parent,new EditText(this),7,52);
        v.setInputType(type);v.setSingleLine();v.setBackground(bg(DARK,12));v.setPadding(dp(14),0,dp(14),0);
        v.setTextColor(TEXT);v.setHintTextColor(MUTED);v.setHint(hint);v.setTextSize(17);return v;
    }
    Switch toggle(LinearLayout parent,String title){
        Switch s=add(parent,new Switch(this),10,48);
        s.setText(title);s.setTextSize(15);s.setTextColor(TEXT);s.setSwitchPadding(dp(12));return s;
    }
    LinearLayout stack(){
        LinearLayout p=new LinearLayout(this);p.setOrientation(LinearLayout.VERTICAL);return p;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences("Main",0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
        LinearLayout box=stack();box.setPadding(dp(22),dp(22),dp(22),dp(24));
        scroll.addView(box);setContentView(scroll);
        label(box,"PixelLink",26,MINT,0).setTypeface(Typeface.DEFAULT_BOLD);
        label(box,Build.MANUFACTURER+"  /  "+Build.MODEL+"    ·    Android "+Build.VERSION.RELEASE,13,MUTED,4);
        LinearLayout panel=add(box,stack(),19,-1);panel.setBackground(bg(CARD,20));panel.setPadding(dp(18),dp(15),dp(18),dp(16));
        status=label(panel,"设备待机",18,TEXT,0);status.setTypeface(Typeface.DEFAULT_BOLD);
        detail=label(panel,"",13,MUTED,4);
        stop=button(panel,"停止共享",0xff412b2d,RED,52);
        stop.setOnClickListener(v->{
            pending=false;stop.setEnabled(false);
            stopService(new Intent(this,Mirror.class));
        });
        settings=add(box,stack(),0,-1);
        label(settings,"服务器地址  /  端口",13,MUTED,18);
        LinearLayout row=add(settings,stack(),0,-1);row.setOrientation(LinearLayout.HORIZONTAL);row.setBaselineAligned(false);row.setGravity(Gravity.TOP);
        host=field(row,"IP 或域名",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        ((LinearLayout.LayoutParams)host.getLayoutParams()).width=0;((LinearLayout.LayoutParams)host.getLayoutParams()).weight=1;
        port=field(row,"8766",InputType.TYPE_CLASS_NUMBER);
        port.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        port.setPadding(dp(5),0,dp(5),0);port.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pp=(LinearLayout.LayoutParams)port.getLayoutParams();
        pp.width=dp(73);pp.leftMargin=dp(7);
        Endpoint saved=Endpoint.parse(prefs.getString("ip",getString(R.string.default_endpoint)));
        host.setText(saved.host);port.setText(Integer.toString(saved.port));
        save=button(row,"保存",CARD,MINT,52);
        LinearLayout.LayoutParams sp=(LinearLayout.LayoutParams)save.getLayoutParams();
        sp.width=dp(62);sp.leftMargin=dp(7);sp.topMargin=dp(7);
        save.setOnClickListener(v->{if(saveAddress()!=null)Toast.makeText(this,"服务器地址已保存",Toast.LENGTH_SHORT).show();});
        label(settings,"本次配对码",13,MUTED,15);
        code=field(settings,"电脑上的 8 位数字",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setSaveEnabled(false);
        control=toggle(settings,"允许电脑控制手机");
        start=button(settings,"开始共享",MINT,0xff0c312b,54);
        start.setOnClickListener(v->connect());
        test=button(settings,"检查 Root 权限",CARD,TEXT,48);
        test.setOnClickListener(v->checkRoot());
        boot=toggle(settings,"开机后提醒连接");
        boot.setChecked(prefs.getBoolean("boot",false)&&BootReminder.permitted(this));
        boot.setOnClickListener(v->{
            if(boot.isChecked()&&!BootReminder.permitted(this)){
                boot.setChecked(false);
                if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},8);
                else Toast.makeText(this,"请在系统设置中允许通知",Toast.LENGTH_LONG).show();
            }else prefs.edit().putBoolean("boot",boot.isChecked()).apply();
        });
        label(settings,"共享需要 Root 授权。仅保存服务器地址，配对码每次更新。开机提醒不会自动共享屏幕。",12,MUTED,6);
        if(b!=null){
            host.setText(b.getString("draft",host.getText().toString()));
            port.setText(b.getString("port",port.getText().toString()));
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putString("draft",host.getText().toString());b.putString("port",port.getText().toString());
    }
    @Override public void onRequestPermissionsResult(int id,String[] permissions,int[] result){
        super.onRequestPermissionsResult(id,permissions,result);
        if(id==8){
            boolean ok=BootReminder.permitted(this);boot.setChecked(ok);prefs.edit().putBoolean("boot",ok).apply();
            if(!ok)Toast.makeText(this,"未开启通知，开机提醒已关闭",Toast.LENGTH_LONG).show();
        }
    }
    String saveAddress(){
        try{
            String name=host.getText().toString().trim().replace('：',':');
            String n=port.getText().toString().trim();
            int value=n.isEmpty()?8766:Integer.parseInt(n);
            if(value<1||value>65535){port.setError("端口范围 1–65535");return null;}
            boolean withPort=name.lastIndexOf(':')>name.lastIndexOf(']');
            Endpoint address=Endpoint.parse(withPort?name:name+":"+value);
            String text=address.toString();
            prefs.edit().putString("ip",text).apply();
            host.setText(address.host);port.setText(Integer.toString(address.port));return text;
        }catch(IllegalArgumentException e){host.setError("请输入有效的 IP 或域名");return null;}
    }
    void connect(){
        if(Mirror.running||testing)return;
        String address=saveAddress();if(address==null)return;
        if(!code.getText().toString().matches("[0-9]{8}")){code.setError("请输入 8 位数字");return;}
        pending=true;pendingSince=SystemClock.elapsedRealtime();start.setEnabled(false);
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(code.getWindowToken(),0);
        startForegroundService(new Intent(this,Mirror.class).putExtra("ip",address)
                .putExtra("code",code.getText().toString()).putExtra("control",control.isChecked()));
        code.setText("");control.setChecked(false);

    }
    void checkRoot(){
        testing=true;render();
        new Thread(()->{
            try(RootSession session=new RootSession()){
                session.open(this);Mirror.status="Root 输入服务已就绪";
            }catch(Exception e){Mirror.status=e.getMessage();}
            runOnUiThread(()->{testing=false;render();});
        }).start();
    }
    @Override protected void onResume(){super.onResume();refresh.run();}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
