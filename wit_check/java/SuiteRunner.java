import static org.junit.platform.engine.discovery.DiscoverySelectors.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.*;
import org.junit.platform.launcher.core.*;
import org.testng.*;
import witcheck.runtime.Probe;

/** Execute inside the disposable worker. Report the cause and test identity independently. */
public final class SuiteRunner implements TestExecutionListener, ITestListener {
  final AtomicInteger ran = new AtomicInteger(), failures = new AtomicInteger();

  static void begin(String id) {
    Probe.begin(id.replaceAll("[\\r\\n\\t]", " "));
  }

  void end(String id, Throwable error) {
    ran.incrementAndGet();
    if (error != null) {
      failures.incrementAndGet();
      var t = error;
      String reason = "ERROR";
      var visited = new HashSet<Throwable>();
      while (t != null && visited.add(t)) {
        if (t instanceof LinkageError
            || t instanceof VirtualMachineError
            || t instanceof ExceptionInInitializerError) {
          reason = "INVALID";
          break;
        }
        if (t instanceof AssertionError) reason = "ASSERTION";
        else if (t instanceof Exception && reason.equals("ERROR")) reason = "EXCEPTION";
        t = t.getCause();
      }
      System.err.println("WITCHECK-FAIL " + reason + "\t" + id);
      error.printStackTrace(System.err);
    }
    System.err.println("WITCHECK-END " + id);
    Probe.end();
  }

  public void executionStarted(TestIdentifier t) {
    if (t.isTest()) begin(t.getUniqueId());
  }

  public void executionFinished(TestIdentifier t, TestExecutionResult result) {
    if (t.isTest() && result.getStatus() != TestExecutionResult.Status.ABORTED)
      end(t.getUniqueId(), result.getThrowable().orElse(null));
    else if (result.getStatus() == TestExecutionResult.Status.FAILED) {
      failures.incrementAndGet();
      System.err.println("WITCHECK-FAIL INVALID\tcontainer");
    }
  }

  String id(ITestResult t) {
    return t.getMethod().getQualifiedName();
  }

  public void onTestStart(ITestResult t) {
    begin(id(t));
  }

  public void onTestSuccess(ITestResult t) {
    end(id(t), null);
  }

  public void onTestFailure(ITestResult t) {
    end(id(t), t.getThrowable());
  }

  public static void main(String[] args) throws Exception {
    var listener = new SuiteRunner();
    var root = Path.of(args[0]);
    if (!args[1].equals("testng")) {
      var builder = LauncherDiscoveryRequestBuilder.request();
      if (args.length > 2) builder.selectors(selectClass(args[2]));
      else builder.selectors(selectClasspathRoots(Set.of(root)));
      LauncherFactory.create().execute(builder.build(), listener);
    }
    if (args[1].equals("testng") || args[1].equals("mixed")) {
      List<Class<?>> tests = new ArrayList<>();
      try (var files = Files.walk(root)) {
        for (var path : files.filter(p -> p.toString().endsWith(".class")).toList()) {
          if (!new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.ISO_8859_1)
              .contains("org/testng/annotations/Test")) continue;
          tests.add(
              Class.forName(
                  root.relativize(path)
                      .toString()
                      .replace(File.separatorChar, '.')
                      .replaceFirst("\\.class$", ""),
                  false,
                  SuiteRunner.class.getClassLoader()));
        }
      }
      if (!tests.isEmpty()) {
        var ng = new TestNG(false);
        ng.setUseDefaultListeners(false);
        ng.setVerbose(0);
        ng.setTestClasses(tests.toArray(Class<?>[]::new));
        ng.addListener(listener);
        ng.run();
        if (ng.hasFailure() && listener.failures.get() == 0) System.exit(3);
      }
    }
    System.err.println("WITCHECK-COUNT " + listener.ran);
    System.exit(listener.failures.get() > 0 ? 1 : listener.ran.get() == 0 ? 2 : 0);
  }
}
