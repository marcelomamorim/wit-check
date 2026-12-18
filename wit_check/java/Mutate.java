import static org.objectweb.asm.Opcodes.*;

import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.pitest.classinfo.ClassName;
import org.pitest.mutationtest.EngineArguments;
import org.pitest.mutationtest.engine.gregor.config.GregorEngineFactory;

/** Emit one panel for both suites. Place an execution marker at the actual edit. */
public class Mutate {
  record Candidate(byte[] bytes, int line, int index, String operator, String description) {}

  static ClassNode parse(byte[] bytes) {
    var node = new ClassNode();
    new ClassReader(bytes).accept(node, 0);
    return node;
  }

  static byte[] write(ClassNode node) {
    var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
    node.accept(writer);
    return writer.toByteArray();
  }

  static MethodNode method(ClassNode node, String name, String desc) {
    return node.methods.stream()
        .filter(m -> m.name.equals(name) && m.desc.equals(desc))
        .findFirst()
        .orElseThrow();
  }

  static List<AbstractInsnNode> code(MethodNode m) {
    return Arrays.stream(m.instructions.toArray()).filter(n -> n.getOpcode() >= 0).toList();
  }

  static int line(AbstractInsnNode n) {
    for (; n != null; n = n.getPrevious()) if (n instanceof LineNumberNode l) return l.line;
    return -1;
  }

  static String signature(AbstractInsnNode n) {
    String s = "" + n.getOpcode();
    if (n instanceof MethodInsnNode i) return s + i.owner + i.name + i.desc;
    if (n instanceof LdcInsnNode i) return s + i.cst;
    if (n instanceof IntInsnNode i) return s + i.operand;
    if (n instanceof IincInsnNode i) return s + i.incr;
    return s;
  }

  static String hash(byte[] b) throws Exception {
    return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(b));
  }

  // Only direct, unambiguous constructions. Never initialize application classes.
  static void replacements(
      List<Candidate> panel, byte[] original, String name, String desc, Map<String, String> pairs) {
    var m = method(parse(original), name, desc);
    var ops = code(m);
    for (int i = 0; i < ops.size(); i++) {
      if (ops.get(i).getOpcode() != ATHROW) continue;
      try {
        if (i < 3
            || !(ops.get(i - 1) instanceof MethodInsnNode ctor)
            || !ctor.name.equals("<init>")) throw new IllegalArgumentException("indirect throw");
        boolean msg = ctor.desc.equals("(Ljava/lang/String;)V");
        int start = i - (msg ? 4 : 3);
        if (start < 0
            || (!msg && !ctor.desc.equals("()V"))
            || (msg && !(ops.get(i - 2) instanceof LdcInsnNode l && l.cst instanceof String))
            || ops.get(start).getOpcode() != NEW
            || ops.get(start + 1).getOpcode() != DUP
            || !((TypeInsnNode) ops.get(start)).desc.equals(ctor.owner))
          throw new IllegalArgumentException("unsupported construction");
        for (var t : m.tryCatchBlocks)
          if (m.instructions.indexOf(t.start) <= m.instructions.indexOf(ops.get(i))
              && m.instructions.indexOf(t.end) > m.instructions.indexOf(ops.get(start)))
            throw new IllegalArgumentException("local handler");
        String from = ctor.owner.replace('/', '.');
        var loader = Mutate.class.getClassLoader();
        Class<?> old = Class.forName(from, false, loader);
        String to =
            pairs.getOrDefault(
                from,
                from.equals("java.lang.IllegalStateException")
                    ? "java.lang.IllegalArgumentException"
                    : "java.lang.IllegalStateException");
        Class<?> next = Class.forName(to, false, loader);
        if (!Exception.class.isAssignableFrom(old)
            || !Exception.class.isAssignableFrom(next)
            || old.isAssignableFrom(next)
            || next.isAssignableFrom(old)
            || RuntimeException.class.isAssignableFrom(old)
                != RuntimeException.class.isAssignableFrom(next)
            || !java.lang.reflect.Modifier.isPublic(next.getModifiers())
            || java.lang.reflect.Modifier.isAbstract(next.getModifiers()))
          throw new IllegalArgumentException("incompatible types");
        next.getConstructor(msg ? new Class<?>[] {String.class} : new Class<?>[0]);
        var node = parse(original);
        var changed = code(method(node, name, desc));
        ((TypeInsnNode) changed.get(start)).desc = to.replace('.', '/');
        ((MethodInsnNode) changed.get(i - 1)).owner = to.replace('.', '/');
        panel.add(
            new Candidate(
                write(node),
                line(ops.get(i)),
                start,
                "EXCEPTION_TYPE_REPLACEMENT",
                from + " -> " + to));
      } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError ex) {
        System.out.println("SKIP\t" + line(ops.get(i)) + "\t" + ex.getMessage());
      }
    }
  }

  public static void main(String[] a) throws Exception {
    Path root = Path.of(a[0]);
    boolean full = a[6].equals("method");
    var operators =
        new ArrayList<>(
            List.of("NEGATE_CONDITIONALS", "CONDITIONALS_BOUNDARY", "REMOVE_CONDITIONALS"));
    if (full)
      operators.addAll(
          List.of(
              "MATH",
              "INCREMENTS",
              "INVERT_NEGS",
              "VOID_METHOD_CALLS",
              "TRUE_RETURNS",
              "FALSE_RETURNS",
              "NULL_RETURNS",
              "EMPTY_RETURNS",
              "PRIMITIVE_RETURNS"));
    var engine =
        new GregorEngineFactory().createEngine(EngineArguments.arguments().withMutators(operators));
    var generator =
        engine.createMutator(
            name -> {
              Path source = root.resolve(name.replace('.', '/') + ".class");
              try {
                return Files.exists(source)
                    ? Optional.of(Files.readAllBytes(source))
                    : Optional.empty();
              } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
              }
            });
    String relative = a[2].replace('.', '/') + ".class";
    byte[] original = Files.readAllBytes(root.resolve(relative));
    var ops = code(method(parse(original), a[3], a[4]));
    var guards = new HashSet<>(Arrays.asList(a[7].split(",")));
    var panel = new ArrayList<Candidate>();
    var pairs = new HashMap<String, String>();
    for (int i = 8; i < a.length; i++) {
      String[] pair = a[i].split("=");
      pairs.put(pair[0], pair[1]);
    }
    for (var change : generator.findMutations(ClassName.fromString(a[2]))) {
      if (!change.getMethod().equals(a[3])
          || !change.getId().getLocation().getMethodDesc().equals(a[4])) continue;
      var bytes = generator.getMutation(change.getId()).getBytes();
      var diff = code(method(parse(bytes), a[3], a[4]));
      int i = 0;
      while (i < Math.min(ops.size(), diff.size())
          && signature(ops.get(i)).equals(signature(diff.get(i)))) i++;
      if (i >= Math.min(ops.size(), diff.size()) || (!full && !guards.contains("" + i))) continue;
      panel.add(
          new Candidate(
              bytes, line(ops.get(i)), i, change.getId().getMutator(), change.getDescription()));
    }
    replacements(panel, original, a[3], a[4], pairs);
    var priority = List.of("NEGATE", "BOUNDARY", "REMOVE", "EXCEPTION_TYPE");
    panel.sort(
        Comparator.comparingInt(
                (Candidate c) ->
                    guards.contains("" + c.index) || c.operator.startsWith("EXCEPTION_") ? 0 : 1)
            .thenComparingInt(
                c -> {
                  for (int j = 0; j < priority.size(); j++)
                    if (c.operator.toUpperCase(Locale.ROOT).contains(priority.get(j))) return j;
                  return 5;
                })
            .thenComparingInt(Candidate::index)
            .thenComparing(Candidate::description));
    var seen = new HashSet<String>();
    for (var c : panel) {
      String raw = hash(c.bytes);
      if (!seen.add(raw)) continue;
      var cls = parse(c.bytes);
      var m = method(cls, a[3], a[4]);
      var marker = new InsnList();
      marker.add(new LdcInsnNode("mutation:" + raw));
      marker.add(new InsnNode(ICONST_0));
      marker.add(
          new MethodInsnNode(
              INVOKESTATIC, "witcheck/runtime/Probe", "hit", "(Ljava/lang/String;Z)V", false));
      m.instructions.insertBefore(code(m).get(c.index), marker);
      byte[] marked = write(cls);
      String digest = hash(marked);
      Path file = Path.of(a[1], digest, relative);
      Files.createDirectories(file.getParent());
      Files.write(file, marked);
      System.out.println(
          String.join("\t", digest, raw, "" + c.line, c.operator, c.description, "" + c.index));
      if (seen.size() >= Integer.parseInt(a[5])) break;
    }
  }
}
