const vscode = require('vscode');
const { spawn } = require('node:child_process');
const fs = require('node:fs/promises');
const path = require('node:path');
const os = require('node:os');

async function chooseRepo() {
  const folders = vscode.workspace.workspaceFolders || [];
  if (folders.length === 1) return folders[0].uri.fsPath;
  if (folders.length > 1) return (await vscode.window.showWorkspaceFolderPick())?.uri.fsPath;
}

async function run(mode, output) {
  if (!vscode.workspace.isTrusted) return;
  const repo = await chooseRepo();
  if (!repo) return;
  const cfg = vscode.workspace.getConfiguration('witcheck');
  const jar = cfg.get('cliJar');
  if (!jar || !path.isAbsolute(jar)) {
    throw new Error('Set witcheck.cliJar to the absolute path of the CLI JAR.');
  }
  await fs.access(jar);
  const args = ['-jar', jar, '--repo', repo];
  let report = 'expaths.html';
  if (mode === 'inspect') {
    args.push('--scope', 'project', '--dry-run');
  } else if (mode === 'generate') {
    const choice = await vscode.window.showQuickPick(['uncovered', 'all'], { placeHolder: 'Which WIT paths should receive tests?' });
    if (!choice) return;
    const agreed = await vscode.window.showWarningMessage(
      'Use the project policy to send selected Java source to the configured model? Usage limits apply.',
      { modal: true }, 'Generate tests');
    if (!agreed) return;
    args.push('--generate', '--scope', 'project', '--selection', choice);
  } else {
    const base = await vscode.window.showInputBox({ prompt: 'Base commit or reference', value: 'HEAD^' });
    if (!base) return;
    const head = await vscode.window.showInputBox({ prompt: 'Head commit or reference', value: 'HEAD' });
    if (!head) return;
    args.push('--base', base, '--head', head, '--scope', 'diff', '--dry-run');
    if (mode === 'history') {
      args.push('--history');
      report = 'history.html';
    }
  }
  const policy = path.join(repo, '.witcheck.yml');
  try {
    await fs.access(policy);
    args.push('--config', policy);
  } catch (err) {
    if (err.code !== 'ENOENT') throw err;
    if (mode === 'generate') throw new Error('Generation requires a project .witcheck.yml.');
  }
  const folder = await fs.mkdtemp(path.join(os.tmpdir(), 'witcheck-vscode-'));
  const results = path.join(folder, 'report');
  args.push('--out', results);
  output.appendLine('WITCheck report directory: ' + results);
  await vscode.window.withProgress({
    location: vscode.ProgressLocation.Notification, title: 'WITCheck', cancellable: true
  }, (_, cancel) => new Promise((resolve, reject) => {
    const child = spawn(cfg.get('java', 'java'), args, { cwd: repo, shell: false });
    const subscription = cancel.onCancellationRequested(() => child.kill());
    child.stdout.on('data', b => output.append(b.toString()));
    child.stderr.on('data', b => output.append(b.toString()));
    child.on('error', reject);
    child.on('close', code => {
      subscription.dispose();
      if (cancel.isCancellationRequested) return resolve();
      if (code !== 0) output.appendLine('WITCheck exited with code ' + code);
      resolve();
    });
  }));
  const file = vscode.Uri.file(path.join(results, report));
  try {
    await fs.access(file.fsPath);
    await vscode.env.openExternal(file);
  } catch (err) {
    output.show();
    throw new Error('Report unavailable. See the WITCheck output channel.');
  }
}

exports.activate = function (context) {
  const output = vscode.window.createOutputChannel('WITCheck');
  context.subscriptions.push(output);
  for (const mode of ['inspect', 'compare', 'history', 'generate']) {
    context.subscriptions.push(vscode.commands.registerCommand('witcheck.' + mode, async () => {
      try { await run(mode, output); }
      catch (err) { vscode.window.showErrorMessage('WITCheck: ' + err.message); }
    }));
  }
};
