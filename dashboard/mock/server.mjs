// Servidor HTTP do mock da API em http://127.0.0.1:8080 (so loopback). Rotas em app.mjs.
import { createServer } from 'node:http';
import { handle } from './app.mjs';

const port = Number(process.env.PORT ?? 8080);
const server = createServer((req, res) => {
  const { status, body } = handle(req.url ?? '/');
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(body));
});

server.listen(port, '127.0.0.1', () => console.log(`mock API em http://127.0.0.1:${port}`));
