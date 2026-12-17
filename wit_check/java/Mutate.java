import java.nio.file.*;
import java.util.*;
import org.pitest.classinfo.ClassName;
import org.pitest.mutationtest.EngineArguments;
import org.pitest.mutationtest.engine.gregor.config.GregorEngineFactory;

public class Mutate {
    public static void main(String[] a) throws Exception {
        Path root=Path.of(a[0]);
        var engine=new GregorEngineFactory().createEngine(EngineArguments.arguments()
            .withMutators(List.of("NEGATE_CONDITIONALS","CONDITIONALS_BOUNDARY","VOID_METHOD_CALLS")));
        var generator=engine.createMutator(name->{
            Path source=root.resolve(name.replace('.','/')+".class");
            try { return Files.exists(source)?Optional.of(Files.readAllBytes(source)):Optional.empty(); }
            catch(java.io.IOException e){ throw new java.io.UncheckedIOException(e); }
        });
        int limit=Integer.parseInt(a[5]), k=0;
        Set<String> seen=new HashSet<>();
        var candidates=new ArrayList<>(generator.findMutations(ClassName.fromString(a[2])));
        candidates.sort(Comparator.comparing(d->d.getId().toString()));
        for(var change:candidates){
            if(!change.getMethod().equals(a[3]) || !change.getId().getLocation().getMethodDesc().equals(a[4])) continue;
            var bytes=generator.getMutation(change.getId()).getBytes();
            String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
            if(!seen.add(hash)) continue;
            Path file=Path.of(a[1],hash,a[2].replace('.','/')+".class");
            Files.createDirectories(file.getParent());
            Files.write(file,bytes);
            System.out.println(hash+"\t"+change.getLineNumber()+"\t"+change.getId().getMutator()+"\t"+change.getDescription());
            if(++k>=limit) break;
        }
    }
}
