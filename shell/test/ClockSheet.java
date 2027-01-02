package info.maxwellyoung.nova;

import android.graphics.*;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Renders the sleep clock to PNGs on a device without opening Koma. From shell/:
 *   KOMA_UNSIGNED=1 bash build.sh && adb push outputs/clocksheet.jar /data/local/tmp/
 *   adb shell CLASSPATH=/data/local/tmp/clocksheet.jar app_process / info.maxwellyoung.nova.ClockSheet OUT JOB...
 * JOB is name,face,HHMM,24|12,night,picture|-,fromHHMM|-,msSinceChange,WxH (a name ending in "box" treats the picture as box art)
 */
public final class ClockSheet {
    public static void main(String[] a) throws Exception {
        try { Typeface.class.getDeclaredMethod("loadPreinstalledSystemFontMap").invoke(null); }
        catch (ReflectiveOperationException e) { System.err.println("fonts: " + e); }
        for (int i = 1; i < a.length; i++) {
            String[] j = a[i].split(",");
            String[] wh = j[8].split("x");
            int w = Integer.parseInt(wh[0]), h = Integer.parseInt(wh[1]);
            DeskClock k = new DeskClock();
            if (!j[5].equals("-")) {
                Bitmap raw = NovaView.decodeClockPicture(new File(j[5])), frame = j[0].endsWith("box") ? null : DeskClock.grade(raw);
                k.setFill(frame != null ? frame : DeskClock.wash(raw), frame == null);
            }
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.drawColor(0xFF000000);
            RectF box = new RectF(0, 0, w, h);
            int face = Integer.parseInt(j[1]), t = Integer.parseInt(j[2]);
            boolean is24 = j[3].equals("24");
            float night = Float.parseFloat(j[4]);
            if (!j[6].equals("-")) {
                int f = Integer.parseInt(j[6]);
                k.draw(c, box, face, f / 100, f % 100, is24, 1f, night, 1000L, true);
                k.draw(c, box, face, t / 100, t % 100, is24, 1f, night, 2000L, true);
                c.drawColor(0xFF000000);
                k.draw(c, box, face, t / 100, t % 100, is24, 1f, night, 2000L + Long.parseLong(j[7]), true);
            } else k.draw(c, box, face, t / 100, t % 100, is24, 1f, night, 1000L, false);
            try (FileOutputStream o = new FileOutputStream(new File(a[0], j[0] + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        }
    }
}
