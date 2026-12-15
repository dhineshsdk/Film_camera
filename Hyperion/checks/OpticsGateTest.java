package studio;
import java.lang.reflect.*;
import java.util.Objects;
import com.s24film.camera.WavefrontOpticsConfig;

public final class OpticsGateTest {
    public WavefrontOpticsConfig live;
    public void commit(WavefrontOpticsConfig config){live=config.copy();}
    public static void main(String[] args) throws Exception {
        OpticsGate gate=new OpticsGate();
        OpticsGateTest host=new OpticsGateTest();
        Field live=OpticsGateTest.class.getField("live");
        Method commit=OpticsGateTest.class.getMethod("commit",WavefrontOpticsConfig.class);
        int count=0;
        for(int lens=0;lens<10;lens++)for(int shape=0;shape<5;shape++)for(int light=0;light<5;light++){
            WavefrontOpticsConfig recipe=new WavefrontOpticsConfig();
            recipe.lensIndex=lens;recipe.bokehShape=shape;recipe.liveDepthBokeh=true;
            recipe.tiltShiftEnabled=true;recipe.mistDensity=.6f;recipe.depthVisMode=2;
            recipe.relightMode=light;recipe.apertureF=1.4f;recipe.lensFxEnabled=false;
            gate.apply(host,live,commit,recipe);
            WavefrontOpticsConfig x=host.live;
            if(x.lensFxEnabled||x.lensIndex!=0||x.liveDepthBokeh||x.relightMode!=0||
               x.mistDensity!=0||x.depthVisMode!=0||x.tiltShiftEnabled||
               x.locaStrength!=0||x.diffractionStrength!=0) throw new AssertionError("bypass");
            WavefrontOpticsConfig edit=(WavefrontOpticsConfig)gate.read(x);
            edit.apertureF=2.8f;
            gate.apply(host,live,commit,edit);
            if(host.live.liveDepthBokeh) throw new AssertionError("edited bypass leaked");
            WavefrontOpticsConfig restore=(WavefrontOpticsConfig)gate.read(host.live);
            restore.lensFxEnabled=true;
            gate.apply(host,live,commit,restore);
            recipe.apertureF=2.8f;recipe.lensFxEnabled=true;
            for(Field f:recipe.getClass().getFields())
                if(!Modifier.isStatic(f.getModifiers())&&!Objects.equals(f.get(host.live),f.get(recipe)))
                    throw new AssertionError(f.getName());
            recipe.lensFxEnabled=false;
            gate.apply(host,live,commit,recipe);
            host.live=new WavefrontOpticsConfig();
            if(!((WavefrontOpticsConfig)gate.read(host.live)).lensFxEnabled)
                throw new AssertionError("stale recipe after external change");
            count++;
        }
        System.out.println(count+" bypass / edit / restore / external change cycles passed");
    }
}
