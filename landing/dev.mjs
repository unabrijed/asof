import { spawn } from "node:child_process";
import { once } from "node:events";
import { createServer, request } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname } from 'node:path';
import waitlist from './api/waitlist.js';
import './build.mjs';

// Start a private loopback service and expose the same public paths as Vercel.
const sandbox = spawn('.venv/bin/python', ['-B', 'dev_sandbox.py'], {
  cwd: new URL('../', import.meta.url), stdio: ['ignore', 'pipe', 'inherit']
});
process.on('exit', () => sandbox.kill());
for (const signal of ['SIGINT', 'SIGTERM']) process.once(signal, () => process.exit(0));
sandbox.on('exit', code => process.exit(code ?? 1));
const [port] = await once(sandbox.stdout, 'data');
const types = {
  '.html': 'text/html; charset=utf-8', '.css': 'text/css', '.js': 'text/javascript',
  '.png': 'image/png', '.svg': 'image/svg+xml', '.webmanifest': 'application/manifest+json',
  '.txt': 'text/plain', '.xml': 'application/xml'
};
createServer(async (req, res) => {
  const path = new URL(req.url, 'http://localhost').pathname;
  if (path === '/api/waitlist') return waitlist(req, res);
  if (/^\/(demo|checks|privacy|terms|health|callback|start|finish|refresh|plaid|truelayer|finverse|\.well-known)(\/|$)/.test(path)) {
    const upstream = request({
      host: '127.0.0.1', port: Number(port), method: req.method, path: req.url, headers: req.headers
    }, response => {
      res.writeHead(response.statusCode, response.headers);
      response.pipe(res);
    });
    upstream.on('error', () => res.writeHead(502).end());
    return req.pipe(upstream);
  }
  const file = path === '/' ? '/index.html' : ['/whitepaper', '/brand'].includes(path) ? path + '.html' : path;
  const type = types[extname(file)];
  if (type && /^\/(brand\/)?[a-z0-9-]+\.[a-z]+$/.test(file)) {
    try {
      const content = await readFile('dist' + file);
      res.writeHead(200, { 'Content-Type': type });
      return res.end(content);
    } catch { /* Missing static file */ }
  }
  res.writeHead(404).end();
}).listen(4173, '127.0.0.1', () => console.log('AsOf at http://127.0.0.1:4173/'));
