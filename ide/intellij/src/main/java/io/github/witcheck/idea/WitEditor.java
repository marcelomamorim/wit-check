package io.github.witcheck.idea;

import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.EditorNotificationPanel;
import com.intellij.ui.EditorNotificationProvider;
import java.util.function.Function;
import javax.swing.JComponent;
import org.jetbrains.annotations.NotNull;

public final class WitEditor implements EditorNotificationProvider {
  @Override
  public Function<? super FileEditor, ? extends JComponent> collectNotificationData(
      @NotNull Project project, @NotNull VirtualFile file) {
    if (!file.isInLocalFileSystem() || !"java".equals(file.getExtension())) return null;
    return editor -> {
      var toolbar = new EditorNotificationPanel(editor, EditorNotificationPanel.Status.Info);
      toolbar.setText("WITCheck · caminhos excepcionais");
      toolbar.createActionLabel("Analisar arquivo", () -> WitAction.run(project, file, "file"));
      toolbar.createActionLabel("Histórico de commits", () -> WitAction.run(project, file, "history"));
      toolbar.createActionLabel("Comparar PR", () -> WitAction.run(project, file, "pr"));
      return toolbar;
    };
  }
}
