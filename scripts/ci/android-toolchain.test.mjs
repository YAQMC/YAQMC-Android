import assert from 'node:assert/strict';
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import {
  ANDROID_NDK_VERSION,
  androidJavaCandidates,
  androidSdkCandidates,
} from '../android-toolchain.mjs';

test('SDK discovery prioritizes explicit configuration and has a Windows fallback', () => {
  const candidates = androidSdkCandidates(
    {
      ANDROID_SDK_ROOT: 'D:\\sdk-explicit',
      ANDROID_HOME: 'D:\\sdk-legacy',
      LOCALAPPDATA: 'C:\\Users\\tester\\AppData\\Local',
    },
    'win32',
  );
  assert.equal(candidates[0], path.resolve('D:\\sdk-explicit'));
  assert.equal(candidates[1], path.resolve('D:\\sdk-legacy'));
  assert.equal(candidates[2], path.resolve('C:\\Users\\tester\\AppData\\Local', 'Android', 'Sdk'));
  assert.equal(ANDROID_NDK_VERSION, '28.2.13676358');
});

test('SDK discovery checks the XDG data directory on Linux', () => {
  const candidates = androidSdkCandidates(
    { HOME: '/home/tester', XDG_DATA_HOME: '/data-home' },
    'linux',
  );
  assert.equal(candidates[0], path.resolve('/home/tester', 'Android', 'Sdk'));
  assert.equal(candidates[1], path.resolve('/data-home', 'Android', 'Sdk'));
});

test('JDK discovery includes local jdk-21 installs on Linux', () => {
  const root = mkdtempSync(path.join(os.tmpdir(), 'yaqmc-jdk-'));
  try {
    const java = path.join(root, '.jdks', 'jdk-21.0.1+1', 'bin', 'java');
    mkdirSync(path.dirname(java), { recursive: true });
    writeFileSync(java, '');
    const candidates = androidJavaCandidates({ HOME: root }, 'linux');
    assert.ok(candidates.includes(java));
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});
