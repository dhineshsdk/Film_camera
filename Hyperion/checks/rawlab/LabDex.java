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
 * The original native stack, merge, render, JPEG encoder and publication remain intact. */
public class LabDex extends RewriterModule {
    static final String LAB="Lstudio/lab/Bracket;", CAM="Lcom/s24film/camera/CameraEngine;";
    static final String STREAM="Ljava/io/ByteArrayOutputStream;", PKG="Lcom/s24film/camera/",
        BLOCKS=PKG+"JpegBlocks;", SAVER=PKG+"DngSaver;";
    final Set<String> sites=new HashSet<>();
    public Rewriter<Method> getMethodRewriter(Rewriters rw){
        return m->{
            boolean image=m.getDefiningClass().equals(CAM.replace(";","$ImageListener;")) && m.getName().equals("onImageAvailable");
            boolean hdr=m.getDefiningClass().equals(CAM) && m.getName().equals("hdrStep");
            boolean open=m.getDefiningClass().equals(CAM) && m.getName().equals("openCameraInternal");
            boolean save=m.getDefiningClass().equals(PKG+"DngSaver$SaveTask;") && m.getName().equals("run");
            if(!image && !hdr && !open && !save)return m;
            var body=m.getImplementation();
            List<Instruction> code=new ArrayList<>();
            for(Instruction i:body.getInstructions()){
                Instruction out=i;
                if(save && i instanceof Instruction21c r && i.getOpcode()==Opcode.NEW_INSTANCE &&
                   r.getReference().toString().equals(STREAM)){
                    sites.add("new"+code.size());
                    out=new ImmutableInstruction21c(Opcode.NEW_INSTANCE,r.getRegisterA(),new ImmutableTypeReference(BLOCKS));
                }
                if(i instanceof ReferenceInstruction ref && ref.getReference() instanceof MethodReference f){
                    if(save && i instanceof Instruction35c r){
                        MethodReference target=null;
                        Opcode op=Opcode.INVOKE_STATIC;
                        if(f.toString().equals(STREAM+"-><init>(I)V")){
                            op=Opcode.INVOKE_DIRECT;
                            target=new ImmutableMethodReference(BLOCKS,"<init>",List.of("I"),"V");
                        }else if(f.toString().equals(STREAM+"->toByteArray()[B")){
                            target=new ImmutableMethodReference(BLOCKS,"defer",List.of(STREAM),STREAM);
                        }else if(f.toString().equals(SAVER+"->injectExifInMemory([BLandroid/hardware/camera2/CaptureResult;Ljava/lang/String;I)[B")){
                            target=new ImmutableMethodReference(PKG+"JpegSave;","pack",List.of(STREAM,
                                "Landroid/hardware/camera2/CaptureResult;","Ljava/lang/String;","I"),"[B");
                        }
                        if(target!=null){
                            sites.add(target.getName()+code.size());
                            out=new ImmutableInstruction35c(op,r.getRegisterCount(),r.getRegisterC(),r.getRegisterD(),
                                r.getRegisterE(),r.getRegisterF(),r.getRegisterG(),target);
                        }
                    }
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
            var omit=new HashSet<>(List.of("Lstudio/ShadowFinish;","Lcom/s24film/camera/PreviewBudget;","Lcom/s24film/camera/DepthPacer;","Lcom/s24film/camera/DepthPacer$$ExternalSyntheticLambda0;"));
            for(var cl:main.getClasses())if(!omit.remove(cl.getType()))keep.add(cl);
            if(!omit.isEmpty())throw new IOException("Missing lab overrides "+omit);
            DexPool.writeTo(args[2],new ImmutableDexFile(main.getOpcodes(),keep));
            DexPool.writeTo(args[1],new DexRewriter(patch).getDexFileRewriter().rewrite(dex));
        }
        if(patch.sites.size()!=9 || !patch.sites.contains("acquire"))throw new IOException("Unexpected lab call sites "+patch.sites);
    }
}
