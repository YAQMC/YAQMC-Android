import { spawnSync } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import process from 'node:process';

export const AMLL_ANDROID_REPOSITORY = 'https://github.com/YAQMC/amll-android.git';
export const AMLL_ANDROID_COMMIT = '1a3e2c413af96001b0e2c01684e60437ba1438c2';

function run(command, args, cwd) {
  const result = spawnSync(command, args, { cwd, stdio: 'inherit' });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error(`${command} exited with ${result.status}`);
}

const tempRoot = process.env.RUNNER_TEMP || os.tmpdir();
const checkout = mkdtempSync(path.join(tempRoot, 'yaqmc-amll-android-'));
try {
  run('git', ['init', '-q'], checkout);
  run('git', ['remote', 'add', 'origin', AMLL_ANDROID_REPOSITORY], checkout);
  run('git', ['fetch', '--depth', '1', 'origin', AMLL_ANDROID_COMMIT], checkout);
  run('git', ['checkout', '--detach', 'FETCH_HEAD'], checkout);
  const actual = spawnSync('git', ['rev-parse', 'HEAD'], {
    cwd: checkout,
    encoding: 'utf8',
  });
  if (actual.status !== 0 || actual.stdout.trim() !== AMLL_ANDROID_COMMIT) {
    throw new Error('AMLL Android checkout did not match the pinned commit');
  }
  const gradlew = path.join(checkout, process.platform === 'win32' ? 'gradlew.bat' : 'gradlew');
  run(gradlew, ['--no-daemon', ':amll:publishReleasePublicationToMavenLocal'], checkout);
  process.stdout.write(`Published dev.yaqmc:amll-android from ${AMLL_ANDROID_COMMIT}\n`);
} finally {
  rmSync(checkout, { recursive: true, force: true });
}
