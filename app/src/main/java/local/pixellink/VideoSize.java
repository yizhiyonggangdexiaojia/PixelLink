package local.pixellink;

import android.graphics.Point;

final class VideoSize {
    static Point fit(int width,int height,int cap,int alignW,int alignH){
        double scale=Math.min(1.0,(double)cap/Math.max(width,height));
        int aw=Math.max(2,alignW),ah=Math.max(2,alignH);
        return new Point((int)Math.round(width*scale)/aw*aw,(int)Math.round(height*scale)/ah*ah);
    }
}
