/**
 * Cross-platform PBKDF2-HMAC-SHA256 passcode verification synchronized with
 * Android's StaffPasscodeHelper.kt (`8918767145aA@$`).
 */

export const DEFAULT_ADMIN_PASSCODE_HASH =
  'pbkdf2$15000$bde520868cecf7bcbd6b483aadf99704$9be21709bc966590be390e4b685d24f6b125e78669aa814063d9cd0f04a29963';

export const DEFAULT_TEACHER_PASSCODE_HASH =
  'pbkdf2$15000$2445891d07e07e2805dc6961e63b12c3$8251b21b88a352de613301b41a2bc26bf8d5587d55f365b836bb923e09ac360f';

const SHA256_K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]);

function sha256Bytes(data: Uint8Array): Uint8Array {
  const bitLen = data.length * 8;
  const paddedLen = Math.ceil((data.length + 9) / 64) * 64;
  const padded = new Uint8Array(paddedLen);
  padded.set(data);
  padded[data.length] = 0x80;

  const view = new DataView(padded.buffer);
  const high = Math.floor(bitLen / 0x100000000);
  const low = bitLen >>> 0;
  view.setUint32(paddedLen - 8, high, false);
  view.setUint32(paddedLen - 4, low, false);

  const h = new Uint32Array([
    0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
    0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
  ]);
  const w = new Uint32Array(64);
  const rotr = (x: number, n: number) => (x >>> n) | (x << (32 - n));

  for (let offset = 0; offset < paddedLen; offset += 64) {
    for (let i = 0; i < 16; i += 1) {
      w[i] = view.getUint32(offset + i * 4, false);
    }
    for (let i = 16; i < 64; i += 1) {
      const s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3);
      const s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
    }

    let [a, b, c, d, e, f, g, hh] = h;
    for (let i = 0; i < 64; i += 1) {
      const S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
      const ch = (e & f) ^ (~e & g);
      const temp1 = (hh + S1 + ch + SHA256_K[i] + w[i]) >>> 0;
      const S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
      const maj = (a & b) ^ (a & c) ^ (b & c);
      const temp2 = (S0 + maj) >>> 0;

      hh = g;
      g = f;
      f = e;
      e = (d + temp1) >>> 0;
      d = c;
      c = b;
      b = a;
      a = (temp1 + temp2) >>> 0;
    }

    h[0] = (h[0] + a) >>> 0;
    h[1] = (h[1] + b) >>> 0;
    h[2] = (h[2] + c) >>> 0;
    h[3] = (h[3] + d) >>> 0;
    h[4] = (h[4] + e) >>> 0;
    h[5] = (h[5] + f) >>> 0;
    h[6] = (h[6] + g) >>> 0;
    h[7] = (h[7] + hh) >>> 0;
  }

  const out = new Uint8Array(32);
  const outView = new DataView(out.buffer);
  for (let i = 0; i < 8; i += 1) {
    outView.setUint32(i * 4, h[i], false);
  }
  return out;
}

function hmacSha256(key: Uint8Array, message: Uint8Array): Uint8Array {
  const blockSize = 64;
  const k = key.length > blockSize ? sha256Bytes(key) : key;
  const iKeyPad = new Uint8Array(blockSize + message.length);
  const oKeyPad = new Uint8Array(blockSize + 32);

  for (let i = 0; i < blockSize; i += 1) {
    const kb = i < k.length ? k[i] : 0;
    iKeyPad[i] = kb ^ 0x36;
    oKeyPad[i] = kb ^ 0x5c;
  }
  iKeyPad.set(message, blockSize);
  const innerHash = sha256Bytes(iKeyPad);
  oKeyPad.set(innerHash, blockSize);
  return sha256Bytes(oKeyPad);
}

function pbkdf2HmacSha256Sync(
  password: string,
  salt: Uint8Array,
  iterations: number,
  keyLengthBytes: number = 32
): Uint8Array {
  const passBytes = new TextEncoder().encode(password);
  const blockCount = Math.ceil(keyLengthBytes / 32);
  const derived = new Uint8Array(keyLengthBytes);

  for (let blockIdx = 1; blockIdx <= blockCount; blockIdx += 1) {
    const u0 = new Uint8Array(salt.length + 4);
    u0.set(salt);
    u0[salt.length] = (blockIdx >>> 24) & 0xff;
    u0[salt.length + 1] = (blockIdx >>> 16) & 0xff;
    u0[salt.length + 2] = (blockIdx >>> 8) & 0xff;
    u0[salt.length + 3] = blockIdx & 0xff;

    let u = hmacSha256(passBytes, u0);
    const t = new Uint8Array(u);

    for (let iter = 2; iter <= iterations; iter += 1) {
      u = hmacSha256(passBytes, u);
      for (let j = 0; j < 32; j += 1) {
        t[j] ^= u[j];
      }
    }

    const offset = (blockIdx - 1) * 32;
    const take = Math.min(32, keyLengthBytes - offset);
    derived.set(t.subarray(0, take), offset);
  }
  return derived;
}

function hexToBytes(hex: string): Uint8Array | null {
  if (!hex || hex.length % 2 !== 0) return null;
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i += 1) {
    const val = Number.parseInt(hex.slice(i * 2, i * 2 + 2), 16);
    if (Number.isNaN(val)) return null;
    out[i] = val;
  }
  return out;
}

function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
}

function constantTimeEquals(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

export function verifyStaffPasscode(
  inputPasscode: string,
  targetSection: 'teacher' | 'admin'
): boolean {
  const storedHash =
    targetSection === 'admin' ? DEFAULT_ADMIN_PASSCODE_HASH : DEFAULT_TEACHER_PASSCODE_HASH;
  const parts = storedHash.split('$');
  if (parts.length !== 4 || parts[0] !== 'pbkdf2') return false;
  const iterations = Number.parseInt(parts[1], 10);
  const salt = hexToBytes(parts[2]);
  if (!Number.isFinite(iterations) || iterations < 1000 || !salt) return false;
  const derivedHex = bytesToHex(pbkdf2HmacSha256Sync(inputPasscode, salt, iterations, 32));
  return constantTimeEquals(derivedHex, parts[3]);
}
