import static org.objectweb.asm.Opcodes.*;

import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/**
 * Recognise conservative exception oracles in compiled tests, including javac lambdas. Emit
 * candidates only. The caller still requires a matching dynamic target hit.
 */
public final class Oracles {
  static String key(MethodInsnNode i) {
    return i.owner.replace('/', '.') + "#" + i.name + i.desc;
  }

  static void emit(ClassNode cls, MethodNode m, MethodInsnNode call, String type) {
    System.out.println(
        cls.name.replace('/', '.')
            + "\t"
            + m.name
            + "\t"
            + key(call)
            + "\t"
            + type.replace('/', '.'));
  }

  static void inspect(ClassNode cls, MethodNode m) {
    var ops = Arrays.stream(m.instructions.toArray()).filter(x -> x.getOpcode() >= 0).toList();
    for (int i = 2; i < ops.size(); i++) {
      if (!(ops.get(i) instanceof MethodInsnNode call)
          || !Set.of("org/junit/Assert", "org/junit/jupiter/api/Assertions", "org/testng/Assert")
              .contains(call.owner)
          || !Set.of("assertThrows", "assertThrowsExactly", "expectThrows").contains(call.name))
        continue;
      if (!(ops.get(i - 1) instanceof InvokeDynamicInsnNode indy)
          || indy.bsmArgs.length < 2
          || !(indy.bsmArgs[1] instanceof Handle h)) continue;
      for (int j = i - 2; j >= 0; j--) {
        if (ops.get(j) instanceof MethodInsnNode || ops.get(j) instanceof JumpInsnNode) break;
        if (!(ops.get(j) instanceof LdcInsnNode l && l.cst instanceof Type t)) continue;
        if (h.getOwner().equals(cls.name))
          for (var lambda : cls.methods) {
            if (!lambda.name.equals(h.getName())
                || !lambda.desc.equals(h.getDesc())
                || (lambda.access & ACC_SYNTHETIC) == 0) continue;
            var calls =
                Arrays.stream(lambda.instructions.toArray())
                    .filter(n -> n instanceof MethodInsnNode)
                    .toList();
            if (calls.size() == 1) emit(cls, m, (MethodInsnNode) calls.get(0), t.getClassName());
          }
        break;
      }
    }
    for (var tc : m.tryCatchBlocks) {
      if (tc.type == null) continue;
      var calls = new ArrayList<MethodInsnNode>();
      for (var n = tc.start.getNext(); n != null && n != tc.end; n = n.getNext())
        if (n instanceof MethodInsnNode c) calls.add(c);
      if (calls.size() != 1) continue;
      var dest = tc.end.getNext();
      while (dest != null && dest.getOpcode() < 0) dest = dest.getNext();
      if (dest instanceof JumpInsnNode jump && dest.getOpcode() == GOTO) dest = jump.label;
      boolean assertion = false;
      for (var n = dest; n != null && n != tc.handler; n = n.getNext()) {
        if (n instanceof JumpInsnNode || n.getOpcode() == RETURN) break;
        if (n instanceof TypeInsnNode t
            && t.getOpcode() == NEW
            && t.desc.equals("java/lang/AssertionError")) assertion = true;
        if (n.getOpcode() == ATHROW) {
          if (assertion) emit(cls, m, calls.get(0), tc.type);
          break;
        }
      }
    }
  }

  public static void main(String[] args) throws Exception {
    try (var all = Files.walk(Path.of(args[0]))) {
      for (Path p : all.filter(f -> f.toString().endsWith(".class")).toList()) {
        var cls = new ClassNode();
        new ClassReader(Files.readAllBytes(p)).accept(cls, 0);
        for (var m : cls.methods) inspect(cls, m);
      }
    }
  }
}
