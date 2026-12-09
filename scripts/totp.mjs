// Prints the current 6-digit TOTP code for a base32 secret (local testing only).
// Usage: node scripts/totp.mjs <BASE32SECRET>
import { createHmac } from 'node:crypto';
const secret = (process.argv[2] || '').toUpperCase().replace(/[^A-Z2-7]/g, '');
if (!secret) { console.error('usage: node scripts/totp.mjs <BASE32SECRET>'); process.exit(1); }
const A = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
let bits = ''; for (const c of secret) bits += A.indexOf(c).toString(2).padStart(5, '0');
const key = Buffer.from(bits.match(/.{8}/g).map((b) => parseInt(b, 2)));
const step = BigInt(Math.floor(Date.now() / 30000));
const msg = Buffer.alloc(8); msg.writeBigUInt64BE(step);
const h = createHmac('sha1', key).update(msg).digest();
const o = h[h.length - 1] & 15;
const code = ((h.readUInt32BE(o) & 0x7fffffff) % 1_000_000).toString().padStart(6, '0');
console.log(code);
