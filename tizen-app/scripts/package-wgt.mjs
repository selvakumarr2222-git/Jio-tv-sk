import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');
const distDir = path.join(rootDir, 'dist');
const tizenDir = path.join(rootDir, 'tizen');
const stageDir = path.join(tizenDir, 'stage');
const outDir = path.join(rootDir, 'out');

const pkg = JSON.parse(fs.readFileSync(path.join(rootDir, 'package.json'), 'utf8'));
const version = pkg.version || '0.1.0';
const wgtName = `JTV-Tizen-${version}-unsigned.wgt`;
const wgtPath = path.join(outDir, wgtName);

if (!fs.existsSync(distDir)) {
  console.error('dist/ not found. Run "npm run build" first.');
  process.exit(1);
}

// Keep <widget version="..."> in sync with package.json without touching <?xml version="1.0"?>
const configXmlSrc = fs.readFileSync(path.join(tizenDir, 'config.xml'), 'utf8');
const configXml = configXmlSrc.replace(
  /(<widget\b[^>]*\bversion=")[^"]+(")/,
  `$1${version}$2`,
);
if (!configXml.startsWith('<?xml version="1.0"')) {
  console.error('Generated config.xml is missing a valid <?xml version="1.0"?> header!');
  process.exit(1);
}

fs.rmSync(stageDir, { recursive: true, force: true });
fs.mkdirSync(stageDir, { recursive: true });
fs.mkdirSync(outDir, { recursive: true });

fs.cpSync(distDir, stageDir, { recursive: true });
fs.writeFileSync(path.join(stageDir, 'config.xml'), configXml, 'utf8');

const iconSrc = path.join(tizenDir, 'icon.png');
if (fs.existsSync(iconSrc)) {
  fs.copyFileSync(iconSrc, path.join(stageDir, 'icon.png'));
}

if (fs.existsSync(wgtPath)) {
  fs.rmSync(wgtPath, { force: true });
}

execFileSync('zip', ['-r', '-9', wgtPath, '.'], {
  cwd: stageDir,
  stdio: 'inherit',
});

const bytes = fs.readFileSync(wgtPath);
const sha256 = createHash('sha256').update(bytes).digest('hex');
const sizeKb = (bytes.byteLength / 1024).toFixed(1);

console.log('');
console.log(`Built ${path.relative(rootDir, wgtPath)} (${sizeKb} KB)`);
console.log(`SHA-256: ${sha256}`);

const profile = process.env.TIZEN_PROFILE;
if (profile) {
  console.log(`\nSigning with Tizen CLI profile "${profile}"...`);
  try {
    execFileSync('tizen', ['package', '-t', 'wgt', '-s', profile, '--', stageDir], {
      stdio: 'inherit',
    });
  } catch (err) {
    console.warn('Tizen CLI signing failed (is Tizen Studio CLI on PATH?):', err.message);
  }
} else {
  console.log('\nTo install on Samsung TV (Tizen 10 / 2026):');
  console.log('  Option A (easiest): Sideload this unsigned .wgt via Apps2Samsung (auto-signs with your DUID).');
  console.log('  Option B (CLI):     TIZEN_PROFILE=<your-profile> npm run package');
}
