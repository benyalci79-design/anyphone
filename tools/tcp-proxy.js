'use strict';

/*
 * Basit TCP proxy: emulatorde calisan host uygulamasina LAN uzerinden erisim icin.
 *
 *   adb -s emulator-5554 forward tcp:9797 tcp:8787
 *   node tools/tcp-proxy.js            -> 0.0.0.0:9798 -> 127.0.0.1:9797
 *
 * Boylece telefondaki izleyici  ws://<PC-IP>:9798  adresine baglanabilir.
 */

const net = require('net');

const LISTEN_PORT = parseInt(process.env.LISTEN_PORT || '9798', 10);
const TARGET_HOST = process.env.TARGET_HOST || '127.0.0.1';
const TARGET_PORT = parseInt(process.env.TARGET_PORT || '9797', 10);

net.createServer((client) => {
  const upstream = net.connect(TARGET_PORT, TARGET_HOST);
  client.pipe(upstream).pipe(client);
  client.on('error', () => upstream.destroy());
  upstream.on('error', () => client.destroy());
}).listen(LISTEN_PORT, '0.0.0.0', () => {
  console.log(`proxy 0.0.0.0:${LISTEN_PORT} -> ${TARGET_HOST}:${TARGET_PORT}`);
});
