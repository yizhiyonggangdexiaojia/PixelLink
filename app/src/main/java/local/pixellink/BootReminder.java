package local.pixellink;

import android.app.*;
import android.content.*;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;

public final class BootReminder extends BroadcastReceiver {
    static boolean permitted(Context c){
        return (Build.VERSION.SDK_INT<33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
                && c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    @Override public void onReceive(Context c,Intent i){
        if(!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) ||
                !c.getSharedPreferences("Main",0).getBoolean("boot",false) || !permitted(c))return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ready","开机提醒",NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open=PendingIntent.getActivity(c,2,new Intent(c,Main.class),PendingIntent.FLAG_IMMUTABLE);
        nm.notify(2,new Notification.Builder(c,"ready").setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("PixelLink · 等待连接").setContentText("打开应用，确认本次屏幕共享")
                .setAutoCancel(true).setContentIntent(open).build());
    }
}
