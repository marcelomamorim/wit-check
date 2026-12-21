package io.github.witcheck;

import java.io.File;
import java.util.*;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.*;

@Mojo(name = "check", defaultPhase = LifecyclePhase.VERIFY)
public final class CheckMojo extends AbstractMojo {
  @Parameter(property = "witcheck.home")
  private File home;

  @Parameter(defaultValue = "${project.basedir}", readonly = true)
  private File repo;

  @Parameter(defaultValue = "${project.build.directory}", readonly = true)
  private File target;

  @Parameter(property = "witcheck.config")
  private File config;

  @Parameter(property = "witcheck.base", defaultValue = "HEAD^")
  private String base;

  @Parameter(property = "witcheck.head", defaultValue = "HEAD")
  private String head;

  @Parameter(property = "witcheck.pr")
  private String pr;

  @Parameter(property = "witcheck.scope")
  private String scope;

  @Parameter(property = "witcheck.target")
  private String selectionTarget;

  @Parameter(property = "witcheck.selection")
  private String selection;

  @Parameter(property = "witcheck.history", defaultValue = "false")
  private boolean history;

  @Override
  public void execute() throws MojoExecutionException {
    var args =
        new ArrayList<>(
            List.of(
                "--repo",
                repo.getAbsolutePath(),
                "--base",
                base,
                "--head",
                head,
                "--out",
                new File(target, "wit-check/" + UUID.randomUUID()).getAbsolutePath()));
    if (home != null) args.addAll(List.of("--home", home.getAbsolutePath()));
    if (scope != null) args.addAll(List.of("--scope", scope));
    if (selectionTarget != null) args.addAll(List.of("--target", selectionTarget));
    if (selection != null) args.addAll(List.of("--selection", selection));
    if (history) args.add("--history");
    if (config != null) args.addAll(List.of("--config", config.getAbsolutePath()));
    if (pr != null) args.addAll(List.of("--pr", pr));
    try {
      if (WitCheck.execute(args.toArray(String[]::new)) != 0)
        throw new MojoExecutionException("WITCheck policy failed");
    } catch (Exception e) {
      throw new MojoExecutionException("WITCheck failed", e);
    }
  }
}
