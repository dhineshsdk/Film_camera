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
    public static void main(String[] args)throws Exception{
        var patch=new LabDex();
        try(ZipFile z=new ZipFile(args[0])){
            var dex=new DexBackedDexFile(Opcodes.forApi(34),z.getInputStream(z.getEntry("classes2.dex")).readAllBytes());
            DexPool.writeTo(args[1],new DexRewriter(patch).getDexFileRewriter().rewrite(dex));
        }
        if(patch.sites.size()!=5 || !patch.sites.contains("acquire"))throw new IOException("Unexpected lab call sites "+patch.sites);
    }
}
