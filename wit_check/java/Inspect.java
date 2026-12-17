import com.sun.source.tree.*;
import com.sun.source.util.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import javax.lang.model.element.*;
import javax.lang.model.type.*;
import javax.tools.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Resolve source overloads with javac and probe the corresponding JVM instructions. */
public class Inspect {
    static JavacTask task;
    static String descriptor(TypeMirror t) {
        t = task.getTypes().erasure(t);
        return switch (t.getKind()) {
            case ARRAY -> "[" + descriptor(((ArrayType)t).getComponentType());
            case DECLARED -> "L" + task.getElements().getBinaryName(
                (TypeElement)((DeclaredType)t).asElement()).toString().replace('.', '/') + ";";
            default -> Map.of("void","V","boolean","Z","char","C","int","I","byte","B",
                "float","F","long","J","double","D","short","S").get(t.toString());
        };
    }
    static void compile(Path src, Path out, String cp) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null,null,null);
             var paths = Files.walk(src)) {
            var sources = paths.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            if (sources.isEmpty()) return;
            var errors = new DiagnosticCollector<JavaFileObject>();
            task = (JavacTask) compiler.getTask(null, files, errors,
                List.of("-proc:none","-g","--release",System.getProperty("release","17"),
                        "-classpath",cp,"-d",out.toString()),null,files.getJavaFileObjectsFromPaths(sources));
            var units = task.parse();
            task.analyze();
            for (var error: errors.getDiagnostics())
                if (error.getKind() == Diagnostic.Kind.ERROR) throw new IllegalArgumentException(error.toString());
            var trees = Trees.instance(task);
            for (var unit: units) {
                var pos = trees.getSourcePositions();
                String code = unit.getSourceFile().getCharContent(true).toString();
                new TreePathScanner<Void,Void>() {
                    public Void visitMethod(MethodTree m, Void unused) {
                        long a = pos.getStartPosition(unit,m), b = pos.getEndPosition(unit,m);
                        if (a<0 || b<0 || m.getBody()==null) return null;
                        var method = (ExecutableElement) trees.getElement(getCurrentPath());
                        var owner = (TypeElement)method.getEnclosingElement();
                        var name = method.getSimpleName().toString();
                        var args = method.getParameters();
                        var desc = args.stream().map(v -> descriptor(v.asType()))
                            .collect(Collectors.joining("","(",")")) + descriptor(method.getReturnType());
                        String signature = owner.getQualifiedName()+"."+
                            (name.equals("<init>") ? owner.getSimpleName() : name) +
                            args.stream().map(v -> v.asType().toString()).collect(Collectors.joining(", ","(",")"));
                        String encoded = Base64.getEncoder().encodeToString(
                            code.substring((int)a,(int)b).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        System.out.println(String.join("\t",task.getElements().getBinaryName(owner).toString(),
                            name,desc,signature,src.relativize(Path.of(unit.getSourceFile().toUri())).toString(),
                            ""+unit.getLineMap().getLineNumber(a),encoded));
                        return null;
                    }
                }.scan(unit,null);
            }
            task.generate();
        }
    }
    static int id(AbstractInsnNode n, Map<AbstractInsnNode,Integer> ids) {
        while(n!=null && n.getOpcode()<0) n=n.getNext();
        return n==null ? ids.size() : ids.get(n);
    }
    static void probe(MethodNode m, String key) {
        var ids = new LinkedHashMap<AbstractInsnNode,Integer>();
        Map<Integer,Integer> lines = new HashMap<>();
        int line=0;
        for (var n:m.instructions) {
            if(n instanceof LineNumberNode l) line=l.line;
            if(n.getOpcode()>=0) { lines.put(ids.size(),line); ids.put(n,ids.size()); }
        }
        Set<Integer> handlers = new HashSet<>();
        for(var tr:m.tryCatchBlocks) handlers.add(id(tr.handler,ids));
        // A conditional and its actual successor execute consecutively on the same thread.
        Set<Integer> destinations=new HashSet<>();
        for(var n:ids.keySet()) {
            if(n instanceof JumpInsnNode j && n.getOpcode()!=GOTO) {
                destinations.add(id(j.label,ids)); destinations.add(ids.get(n)+1);
            } else if(n instanceof TableSwitchInsnNode sw){
                destinations.add(id(sw.dflt,ids));
                sw.labels.forEach(l->destinations.add(id(l,ids)));
            } else if(n instanceof LookupSwitchInsnNode sw){
                destinations.add(id(sw.dflt,ids));
                sw.labels.forEach(l->destinations.add(id(l,ids)));
            }
        }
        // Resolve all labels against the original instruction list first. Back edges
        // and exception handlers may point to instructions already seen in this pass.
        Map<AbstractInsnNode, InsnList> probes=new LinkedHashMap<>();
        for(var n:ids.keySet()) {
            int i=ids.get(n), op=n.getOpcode();
            Set<Integer> next = new TreeSet<>(), exceptional = new TreeSet<>();
            if(n instanceof JumpInsnNode j) next.add(id(j.label,ids));
            if(n instanceof TableSwitchInsnNode sw) {
                next.add(id(sw.dflt,ids));
                sw.labels.forEach(l->next.add(id(l,ids)));
            } else if(n instanceof LookupSwitchInsnNode sw) {
                next.add(id(sw.dflt,ids));
                sw.labels.forEach(l->next.add(id(l,ids)));
            } else if(op!=GOTO && op!=ATHROW && (op<IRETURN || op>RETURN) && i+1<ids.size()) next.add(i+1);
            for(var tr:m.tryCatchBlocks)
                if(i>=id(tr.start,ids) && i<id(tr.end,ids)) exceptional.add(id(tr.handler,ids));
            List<String> tags = new ArrayList<>();
            if(i==0) tags.add("ENTRY");
            if(op==ATHROW) tags.add("ATHROW");
            if(handlers.contains(i)) tags.add("HANDLER");
            if(n instanceof MethodInsnNode call && call.name.matches("requireNonNull.*|check[A-Z].*|validate.*"))
                tags.add("CALL:"+call.owner+"."+call.name);
            System.out.println(key+"\t"+i+"\t"+lines.get(i)+"\t"+op+"\t"+next+"\t"+exceptional+"\t"+String.join(",",tags));
            if(!tags.isEmpty() || next.size()>1 || destinations.contains(i)){
                InsnList hit=new InsnList();
                hit.add(new LdcInsnNode(key+"#"+i));
                hit.add(new InsnNode(next.size()>1 ? ICONST_1 : ICONST_0));
                hit.add(new MethodInsnNode(INVOKESTATIC,"witcheck/runtime/Probe","hit","(Ljava/lang/String;Z)V",false));
                probes.put(n,hit);
            }
        }
        probes.forEach((instruction,hit)->m.instructions.insertBefore(instruction,hit));
    }
    public static void main(String[] a) throws Exception {
        if(a[0].equals("compile")) { compile(Path.of(a[1]),Path.of(a[2]),a[3]); return; }
        var selection = new HashSet<>(Files.readAllLines(Path.of(a[3])));
        for(String cls:selection.stream().map(s->s.split("#")[0]).distinct().sorted().toList()){
            String relative=cls.replace('.','/')+".class";
            var node=new ClassNode();
            new ClassReader(Files.readAllBytes(Path.of(a[1],relative))).accept(node,0);
            for(var m:node.methods){
                String key=cls+"#"+m.name+m.desc;
                if(selection.contains(key)) probe(m,key);
            }
            var writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            Path file=Path.of(a[2],relative);
            Files.createDirectories(file.getParent());
            Files.write(file,writer.toByteArray());
        }
    }
}
