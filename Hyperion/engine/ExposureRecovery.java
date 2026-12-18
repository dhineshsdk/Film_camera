package studio;

import android.os.Handler;
import studio.capture.PhotoPolicy;
import android.util.Log;
import java.lang.reflect.Field;
import java.util.HashMap;

/** Watch for a clipped startup reference. Keep the film controller as the only AE writer. */
final class ExposureRecovery {
  private final HashMap<String,Field> fields = new HashMap<>();
  private volatile boolean pending, disabled;
  private long nextCheck;
  private Object lastSession;
  private int consecutive,highSamples;
  private boolean recoveringDark;
  private final PortraDaylight daylight=new PortraDaylight();
  private static volatile java.lang.ref.WeakReference<Object> protectedSession=new java.lang.ref.WeakReference<>(null);

  static boolean protectedFor(Object session){
    return session!=null && session==protectedSession.get();
  }
  private void publish(Object session){
    if(protectedSession.get()!=session)protectedSession=new java.lang.ref.WeakReference<>(session);
  }

  private Field field(Object camera, String name) throws ReflectiveOperationException {
    Field f = fields.get(name);
    if (f == null) {
      f = camera.getClass().getDeclaredField(name);
      f.setAccessible(true);
      fields.put(name, f);
    }
    return f;
  }

  static boolean clipped(float target, float[] zones) {
    if (!(target > .18f) || zones == null || zones.length < 26 || !(zones[25] > .10f)) return false;
    int bright = 0;
    for (int i = 0; i < 25; i++) if (zones[i] > .18f) bright++;
    return bright >= 12;
  }

  void sample(HyperionAdapter adapter, long ms) {
    if (disabled || pending || ms < nextCheck) return;
    nextCheck = ms + 240;
    Object camera = adapter.getObjField("cameraEngine");
    if (camera == null) return;
    try {
      Handler handler = (Handler)field(camera,"cameraHandler").get(camera);
      if (handler == null) return;
      pending = true;
      if (!handler.post(() -> {
        try {
          Object session = field(camera,"captureSession").get(camera);
          if (session != lastSession) {
            lastSession = session;highSamples=0;
            daylight.clear();
            publish(null);
            consecutive = 0;
          }
          if(session==null || adapter.isCaptureInFlight())return;
          Field reference = field(camera,"aeTargetRawMean");
          float target = reference.getFloat(camera);
          boolean portra=adapter.getActiveLookIndex()==PortraDaylight.STOCK
                  && StillWorker.automaticPhoto(adapter.activity);
          boolean blocked=adapter.getIntField("cameraMode",-1) != 0 || adapter.getFloatField("userEvStops",1f) != 0f
              || !field(camera,"manualAeActive").getBoolean(camera)
              || field(camera,"manualIso").getInt(camera) != 0
              || field(camera,"manualShutterNs").getLong(camera) != 0
              || field(camera,"pushStops").getInt(camera) != 0
              || field(camera,"tapMeterActive").getBoolean(camera)
              || field(camera,"aeAfLocked").getBoolean(camera)
              || field(camera,"videoHold").getBoolean(camera)
              || field(camera,"videoMode").getBoolean(camera)
              || field(camera,"stackActive").getBoolean(camera);
          if(blocked || !portra){
            float restored=daylight.release(target);
            if(restored!=target)reference.setFloat(camera,restored);
            publish(null);
            target=restored;
          }
          if(blocked){consecutive=highSamples=0;return;}
          float[] zones=(float[])field(camera,"zoneBuf").get(camera);
          if(portra && System.nanoTime()-field(camera,"lastRawArrivalNs").getLong(camera)<500000000L){
            float next=daylight.update(target,zones,field(camera,"resultIso").getInt(camera),
                    field(camera,"resultExposureNs").getLong(camera));
            if(next!=target){
              reference.setFloat(camera,next);
              Log.i("StudioMeter","Portra daylight "+target+" -> "+next+" clip="+zones[25]);
            }
            publish(daylight.active()?session:null);
            if(daylight.active() || next!=target){consecutive=highSamples=0;return;}
          }
          boolean dark=target>0 && target<.022f && zones!=null && zones.length>=26
              && zones[25]<.001f && field(camera,"resultIso").getInt(camera)<1600;
          if (dark) {
            int shadow=0;
            for(int i=0;i<25;i++)if(zones[i]>0 && zones[i]<.025f)shadow++;
            dark=shadow>=18;
          }
          if (!dark && !clipped(target,zones)) {
            int iso=field(camera,"resultIso").getInt(camera);
            long ns=field(camera,"resultExposureNs").getLong(camera);
            int level=PhotoPolicy.light(iso,ns);
            float ceiling=PhotoPolicy.filmCeiling(level,iso);
            // Only trim an elevated automatic anchor once the meter has settled.
            // The film engine retains control of ISO, integration time and the film curve.
            if(level>=2 && iso<1600 && target>ceiling+.003f && target<=.090f
                    && zones!=null && zones.length>=26 && zones[25]>=0
                    && System.nanoTime()-field(camera,"lastRawArrivalNs").getLong(camera)<500000000L){
                if(++highSamples>=4){
                    reference.setFloat(camera,ceiling);
                    Log.i("StudioMeter","Auto target "+target+" -> "+ceiling+" iso="+iso);
                    highSamples=0;
                }
            }else highSamples=0;
            consecutive = 0;
            return;
          }
          highSamples=0;
          if (recoveringDark!=dark) { recoveringDark=dark; consecutive=0; }
          if (++consecutive >= (dark?5:3)) {
            // Re-anchor only the abnormal reference, never force shutter speed or ISO.
            reference.setFloat(camera,dark?.055f:.08f);
            Log.i("StudioMeter","Recovered abnormal auto reference " + target);
            consecutive = 0;
          }
        } catch (ReflectiveOperationException | RuntimeException e) {
          disabled = true;
          Log.w("StudioMeter","Incompatible camera",e);
        } finally { pending = false; }
      })) pending = false;
    } catch (ReflectiveOperationException | RuntimeException e) {
      disabled = true;
      Log.w("StudioMeter","Camera handler unavailable",e);
    }
  }
}
