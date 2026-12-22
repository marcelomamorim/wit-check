package io.github.witcheck.idea;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.OrderEnumerator;
import com.intellij.openapi.roots.OrderRootType;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.LinkedHashSet;
import java.util.Set;

final class WitCli {
  private static final String COORDINATE = "Maven: io.github.marcelomamorim:witcheck-core:jar:cli:";
  private static final String REPOSITORY_PATH = "/io/github/marcelomamorim/witcheck-core/";

  private WitCli() {}

  static String fromMaven(Project project, VirtualFile file) {
    Module module = file == null ? null : ModuleUtilCore.findModuleForFile(file, project);
    if (module != null) {
      var matches = new LinkedHashSet<String>();
      collect(OrderEnumerator.orderEntries(module), matches);
      if (!matches.isEmpty()) return only(matches);
    }
    var matches = new LinkedHashSet<String>();
    collect(OrderEnumerator.orderEntries(project), matches);
    return only(matches);
  }

  private static void collect(OrderEnumerator entries, Set<String> matches) {
    entries.librariesOnly().forEachLibrary(library -> {
      String name = library.getName();
      for (VirtualFile root : library.getFiles(OrderRootType.CLASSES)) {
        VirtualFile jar = VfsUtilCore.getVirtualFileForJar(root);
        if (jar == null || !jar.isInLocalFileSystem()) continue;
        String path = jar.getPath();
        if (!jar.getName().matches("witcheck-core-.+-cli\\.jar")) continue;
        if ((name != null && name.startsWith(COORDINATE)) || path.contains(REPOSITORY_PATH)) {
          matches.add(path);
        }
      }
      return true;
    });
  }

  private static String only(Set<String> matches) {
    return matches.size() == 1 ? matches.iterator().next() : null;
  }
}
