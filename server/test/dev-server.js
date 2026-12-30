// Local server for trying the app in an emulator: node test/dev-server.js
// Nothing leaves the machine; GET /pushes shows what the receiving phone would get.
import http from 'node:http';
import { pushes } from './helpers.js';

const routes = {};
for (const n of ['pair', 'send', 'register', 'plan']) routes[`/api/${n}`] = (await import(`../api/${n}.js`)).default;

http.createServer(async (req, res) => {
  res.status = (s) => { res.statusCode = s; return res; };
  res.json = (b) => { res.setHeader('content-type', 'application/json'); res.end(JSON.stringify(b)); };
  if (req.url === '/pushes') return res.json(pushes);
  if (!routes[req.url]) return res.status(404).json({ ok: false, error: 'Not found' });
  await routes[req.url](req, res);
  console.log(req.url, res.statusCode);
}).listen(3000, () => console.log('http://localhost:3000'));
