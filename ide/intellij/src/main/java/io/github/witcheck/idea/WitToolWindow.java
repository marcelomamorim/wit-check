package io.github.witcheck.idea;

import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.content.ContentFactory;
import com.intellij.util.ui.JBUI;
import java.awt.Component;
import java.awt.event.ActionListener;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JPanel;
import org.jetbrains.annotations.NotNull;

public final class WitToolWindow implements ToolWindowFactory, DumbAware {
  @Override
  public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
    JPanel panel = new JBPanel<>();
    panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
    panel.setBorder(JBUI.Borders.empty(16));
    var title = new JBLabel("Caminhos excepcionais");
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    panel.add(title);
    panel.add(Box.createVerticalStrut(JBUI.scale(8)));
    var hint = new JBLabel("<html>Selecione um arquivo Java no editor para analisá-lo.</html>");
    hint.setAlignmentX(Component.LEFT_ALIGNMENT);
    panel.add(hint);
    panel.add(Box.createVerticalStrut(JBUI.scale(12)));
    button(panel, "Analisar arquivo ativo", event -> {
      var editor = FileEditorManager.getInstance(project);
      VirtualFile[] files = editor.getSelectedFiles();
      if (files.length == 0 || !"java".equals(files[0].getExtension())) {
        hint.setText("<html>Abra um arquivo .java e tente novamente.</html>");
        return;
      }
      hint.setText("Arquivo ativo: " + files[0].getName());
      WitAction.run(project, files[0], "file");
    });
    button(panel, "Analisar projeto", event -> WitAction.run(project, null, "inspect"));
    button(panel, "Histórico de commits", event -> WitAction.run(project, null, "history"));
    button(panel, "Comparar PR", event -> WitAction.run(project, null, "pr"));
    button(panel, "Gerar testes", event -> WitAction.run(project, null, "generate"));
    panel.add(Box.createVerticalStrut(JBUI.scale(9)));
    button(panel, "Configurar JAR manualmente", event -> WitAction.run(project, null, "configure"));
    panel.add(Box.createVerticalGlue());
    var content = ContentFactory.getInstance().createContent(panel, "", false);
    toolWindow.getContentManager().addContent(content);
  }

  private static void button(JPanel panel, String label, ActionListener action) {
    var button = new JButton(label);
    button.setAlignmentX(Component.LEFT_ALIGNMENT);
    button.addActionListener(action);
    panel.add(button);
    panel.add(Box.createVerticalStrut(JBUI.scale(6)));
  }
}
