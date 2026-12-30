import java.io.*;
import java.util.*;
import java.util.zip.ZipFile;
import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.instruction.formats.*;
import com.android.tools.smali.dexlib2.iface.reference.*;
import com.android.tools.smali.dexlib2.dexbacked.*;
import com.android.tools.smali.dexlib2.immutable.*;
import com.android.tools.smali.dexlib2.immutable.reference.*;
import com.android.tools.smali.dexlib2.immutable.instruction.*;
import com.android.tools.smali.dexlib2.rewriter.*;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;

/** Route camera call sites in the audited lab copy through Java adapters.
 * The original native stack, merge, render, and save implementations stay intact. */
public class LabDex extends RewriterModule {
    static final String LAB="Lstudio/lab/Bracket;", CAM="Lcom/s24film/camera/CameraEngine;";
    final Set<String> sites=new HashSet<>();
    public Rewriter<Method> getMethodRewriter(Rewriters rw){
        return m->{
            boolean image=m.getDefiningClass().equals(CAM.replace(";","$ImageListener;")) && m.getName().equals("onImageAvailable");
            boolean hdr=m.getDefiningClass().equals(CAM) && m.getName().equals("hdrStep");
            boolean open=m.getDefiningClass().equals(CAM) && m.getName().equals("openCameraInternal");
            if(!image && !hdr && !open)return m;
            var body=m.getImplementation();
            List<Instruction> code=new ArrayList<>();
            for(Instruction i:body.getInstructions()){
                Instruction out=i;
                if(i instanceof ReferenceInstruction ref && ref.getReference() instanceof MethodReference f){
                    if(open && f.getName().equals("setOnImageAvailableListener") && i instanceof Instruction35c r){
                        sites.add("listener"+code.size());
                        out=new ImmutableInstruction35c(Opcode.INVOKE_STATIC,3,r.getRegisterC(),r.getRegisterD(),r.getRegisterE(),0,0,
                            new ImmutableMethodReference(LAB,"register",List.of("Landroid/media/ImageReader;",
                              "Landroid/media/ImageReader$OnImageAvailableListener;","Landroid/os/Handler;"),"V"));
                    }
                    if(image && f.getName().equals("acquireLatestImage") && i instanceof Instruction3rc r){
                        sites.add("acquire");
                        out=new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,r.getStartRegister(),1,
                            new ImmutableMethodReference(LAB,"acquire",List.of("Landroid/media/ImageReader;"),"Landroid/media/Image;"));
                    }
                    if(hdr && f.getName().equals("applyManualExposure") && i instanceof Instruction35c r){
                        sites.add("schedule"+code.size());
                        out=new ImmutableInstruction35c(Opcode.INVOKE_STATIC,1,r.getRegisterC(),0,0,0,0,
                            new ImmutableMethodReference(LAB,"schedule",List.of("Ljava/lang/Object;"),"V"));
                    }
                }
                code.add(out);
            }
            var impl=new ImmutableMethodImplementation(body.getRegisterCount(),code,body.getTryBlocks(),body.getDebugItems());
            return new ImmutableMethod(m.getDefiningClass(),m.getName(),m.getParameters(),m.getReturnType(),
                m.getAccessFlags(),m.getAnnotations(),m.getHiddenApiRestrictions(),impl);
        };
    }
    static Set<String> api(ClassDef c){
        var names=new HashSet<String>();
        for(var m:c.getMethods())if((m.getAccessFlags()&2)==0)
            names.add(m.getName()+m.getParameterTypes()+m.getReturnType()+"/"+(m.getAccessFlags()&9));
        for(var f:c.getFields())if((f.getAccessFlags()&2)==0)
            names.add(f.getName()+f.getType()+"/"+(f.getAccessFlags()&9));
        return names;
    }
    static void verify(ZipFile apk,ZipFile lab)throws Exception{
        var all=new HashMap<String,ClassDef>();
        var counts=new HashMap<String,Integer>();
        for(String file:List.of("classes.dex","classes2.dex")){
            var d=new DexBackedDexFile(Opcodes.forApi(34),apk.getInputStream(apk.getEntry(file)).readAllBytes());
            for(var c:d.getClasses())counts.merge(c.getType(),1,Integer::sum);
        }
        for(String file:List.of("classes.dex","classes2.dex","classes3.dex")){
            var d=new DexBackedDexFile(Opcodes.forApi(34),lab.getInputStream(lab.getEntry(file)).readAllBytes());
            for(var c:d.getClasses()){
                String type=c.getType();
                if(counts.containsKey(type)){
                    if(counts.merge(type,-1,Integer::sum)<0)throw new IOException("Extra definition "+type);
                }else if(all.containsKey(type))throw new IOException("Duplicate "+type);
                all.putIfAbsent(type,c); // primary wins for pre-existing Studio overrides
            }
        }
        for(var entry:counts.entrySet())if(entry.getValue()!=0)throw new IOException("Missing "+entry.getKey());
        var orig=new DexBackedDexFile(Opcodes.forApi(34),apk.getInputStream(apk.getEntry("classes.dex")).readAllBytes());
        for(var c:orig.getClasses()){
            var replacement=all.get(c.getType());
            if(replacement==null)throw new IOException("Missing "+c.getType());
            var missing=api(c);
            missing.removeAll(api(replacement));
            if(!missing.isEmpty())throw new IOException(c.getType()+" incompatible "+missing);
        }
        System.out.println("Verified primary DEX interfaces and no added duplicates across "+all.size()+" types");
    }
    public static void main(String[] args)throws Exception{
        if(args.length==2){
            try(var a=new ZipFile(args[0]);var b=new ZipFile(args[1])){verify(a,b);}
            return;
        }
        var patch=new LabDex();
        try(ZipFile z=new ZipFile(args[0])){
            var dex=new DexBackedDexFile(Opcodes.forApi(34),z.getInputStream(z.getEntry("classes2.dex")).readAllBytes());
            var main=new DexBackedDexFile(Opcodes.forApi(34),z.getInputStream(z.getEntry("classes.dex")).readAllBytes());
            var keep=new ArrayList<ClassDef>();
            var omit=new HashSet<>(List.of("Lstudio/ShadowFinish;","Lcom/s24film/camera/PreviewBudget;"));
            for(var cl:main.getClasses())if(!omit.remove(cl.getType()))keep.add(cl);
            if(!omit.isEmpty())throw new IOException("Missing lab overrides "+omit);
            DexPool.writeTo(args[2],new ImmutableDexFile(main.getOpcodes(),keep));
            DexPool.writeTo(args[1],new DexRewriter(patch).getDexFileRewriter().rewrite(dex));
        }
        if(patch.sites.size()!=5 || !patch.sites.contains("acquire"))throw new IOException("Unexpected lab call sites "+patch.sites);
    }
}
