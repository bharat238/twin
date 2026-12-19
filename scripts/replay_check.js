#!/usr/bin/env node
/**
 * Pure Node verifier for Twin RunRecord JSON integrity and ScorePlausibility bounds (M6 / V5).
 *
 * Matches Kotlin `RunRecorder.computeRunHash` byte-for-byte:
 *   header = int64(seed) | int32(rulesVersion) | int32(finalScore) | int64(durationMs)
 *            | int32(traceBytes.length) | int32(passTicks.length)
 *   chain  = SHA256(header)
 *   for each 64-byte chunk of traceBytes: chain = SHA256(chain || chunk)
 *   if passTicks.length > 0: chain = SHA256(chain || int32be(passTicks...))
 *
 * NOTE: This script validates hash-chain integrity and plausibility bounds only.
 * Full L5 server-side physics replay verification requires porting Engine.kt's
 * fixed-timestep 120 Hz simulation into a trusted server worker.
 *
 * Usage:
 *   node scripts/replay_check.js <run-record.json>
 */

const fs = require('node:fs');
const crypto = require('node:crypto');

const MAX_SCORE = 1000;
const MIN_MS_PER_POINT = 300;
const MAX_RUN_DURATION_MS = 14_400_000;
const MAX_TRACE_BYTES = 10_240;
const MAX_PASS_TICKS = 1_200;

function sha256(bufs) {
  const h = crypto.createHash('sha256');
  for (const b of bufs) h.update(b);
  return h.digest();
}

function computeRunHash(rec) {
  const traceBytes = Buffer.from(rec.traceBase64 || '', 'base64');
  const passTicks = Array.isArray(rec.passTicks) ? rec.passTicks : [];
  const header = Buffer.alloc(32);
  header.writeBigInt64BE(BigInt(rec.seed), 0);
  header.writeInt32BE(Number(rec.rulesVersion), 8);
  header.writeInt32BE(Number(rec.finalScore), 12);
  header.writeBigInt64BE(BigInt(rec.durationMs), 16);
  header.writeInt32BE(traceBytes.length, 24);
  header.writeInt32BE(passTicks.length, 28);

  let chain = sha256([header]);
  for (let offset = 0; offset < traceBytes.length; offset += 64) {
    const chunk = traceBytes.subarray(offset, Math.min(offset + 64, traceBytes.length));
    chain = sha256([chain, chunk]);
  }
  if (passTicks.length > 0) {
    const tickBuf = Buffer.alloc(passTicks.length * 4);
    passTicks.forEach((t, i) => tickBuf.writeInt32BE(Number(t), i * 4));
    chain = sha256([chain, tickBuf]);
  }
  return { hash: chain.toString('hex'), traceLength: traceBytes.length, passCount: passTicks.length };
}

function verifyRecord(rec) {
  const errors = [];
  const score = Number(rec.finalScore);
  const dur = Number(rec.durationMs);
  if (!Number.isInteger(score) || score < 0 || score > MAX_SCORE) {
    errors.push(`Invalid score: ${score} (must be 0..${MAX_SCORE})`);
  }
  if (!Number.isInteger(dur) || dur < 0 || dur > MAX_RUN_DURATION_MS) {
    errors.push(`Invalid durationMs: ${dur} (must be 0..${MAX_RUN_DURATION_MS})`);
  } else if (score > 0 && dur > 0 && dur < score * MIN_MS_PER_POINT) {
    errors.push(`Implausible durationMs: ${dur} < ${score * MIN_MS_PER_POINT}`);
  }
  const { hash, traceLength, passCount } = computeRunHash(rec);
  if (traceLength > MAX_TRACE_BYTES) errors.push(`Trace too large: ${traceLength} > ${MAX_TRACE_BYTES}`);
  if (passCount > MAX_PASS_TICKS) errors.push(`Too many pass ticks: ${passCount} > ${MAX_PASS_TICKS}`);
  if (typeof rec.runHash !== 'string' || !/^[0-9a-f]{64}$/.test(rec.runHash)) {
    errors.push('Invalid runHash format (expected 64 lowercase hex chars)');
  } else if (rec.runHash !== hash) {
    errors.push(`runHash mismatch: expected ${hash}, got ${rec.runHash}`);
  }
  return { ok: errors.length === 0, computedHash: hash, errors };
}

if (require.main === module) {
  const filePath = process.argv[2];
  if (!filePath) {
    console.error('Usage: node scripts/replay_check.js <run-record.json>');
    process.exit(1);
  }
  const raw = JSON.parse(fs.readFileSync(filePath, 'utf8'));
  const result = verifyRecord(raw);
  console.log(JSON.stringify(result, null, 2));
  process.exit(result.ok ? 0 : 1);
}

module.exports = { computeRunHash, verifyRecord };
