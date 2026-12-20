import fs from 'node:fs';
import path from 'node:path';

const INPUT_HTML = 'FSP_Hannover_Reviewed_1200.html';
const WEB_DIR = path.join('app', 'src', 'main', 'assets', 'web');
const JS_DIR = path.join(WEB_DIR, 'js');
const NDS_DIR = path.join(WEB_DIR, 'nds_pages');

if (!fs.existsSync(INPUT_HTML)) {
  throw new Error(`Missing ${INPUT_HTML} in repository root.`);
}

fs.mkdirSync(JS_DIR, { recursive: true });
fs.mkdirSync(NDS_DIR, { recursive: true });

let html = fs.readFileSync(INPUT_HTML, 'utf8');

const ndsMarker = 'const NDS_PAGE_IMAGES = {';
const ndsStart = html.indexOf(ndsMarker);
if (ndsStart !== -1) {
  const ndsEnd = html.indexOf('};', ndsStart) + 2;
  const rawJson = html.slice(ndsStart + 'const NDS_PAGE_IMAGES = '.length, ndsEnd - 1);
  const ndsObj = JSON.parse(rawJson);
  const pathMap = {};

  for (const [key, dataUri] of Object.entries(ndsObj)) {
    const match = /^data:image\/([a-zA-Z0-9+.-]+);base64,(.+)$/s.exec(dataUri);
    if (!match) {
      pathMap[key] = dataUri;
      continue;
    }
    const ext = match[1].toLowerCase() === 'jpeg' ? 'jpg' : match[1].toLowerCase();
    const safeKey = String(key).replace(/[^a-zA-Z0-9_-]/g, '_');
    const fileName = `p_${safeKey}.${ext}`;
    fs.writeFileSync(path.join(NDS_DIR, fileName), Buffer.from(match[2], 'base64'));
    pathMap[key] = `nds_pages/${fileName}`;
  }

  html = html.slice(0, ndsStart) + `const NDS_PAGE_IMAGES = ${JSON.stringify(pathMap)};` + html.slice(ndsEnd);
  console.log(`Extracted ${Object.keys(pathMap).length} archive images.`);
}

const scriptRegex = /<script\b[^>]*>([\s\S]*?)<\/script>/g;
let match;
let idx = 0;
let lastEnd = 0;
const chunks = [];

while ((match = scriptRegex.exec(html)) !== null) {
  chunks.push(html.slice(lastEnd, match.index));
  const code = match[1];
  const byteLen = Buffer.byteLength(code, 'utf8');
  if (idx > 0 && byteLen > 60 * 1024) {
    const fileName = `bundle_${idx}.js`;
    fs.writeFileSync(path.join(JS_DIR, fileName), code, 'utf8');
    chunks.push(`<script src="js/${fileName}" charset="UTF-8"></script>`);
    console.log(`Externalized script #${idx} -> js/${fileName}`);
  } else {
    chunks.push(match[0]);
  }
  lastEnd = scriptRegex.lastIndex;
  idx++;
}
chunks.push(html.slice(lastEnd));
html = chunks.join('');

const vpIdx = html.indexOf('<meta name="viewport"');
if (vpIdx !== -1 && !html.includes('js/android-bridge.js')) {
  html =
    html.slice(0, vpIdx) +
    '<script src="js/android-bridge.js" charset="UTF-8"></script>\n  ' +
    html.slice(vpIdx);
}

fs.writeFileSync(path.join(WEB_DIR, 'index.html'), html, 'utf8');
console.log(`Done: index.html = ${(Buffer.byteLength(html, 'utf8') / 1024).toFixed(1)} KB`);
