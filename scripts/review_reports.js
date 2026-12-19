#!/usr/bin/env node
/**
 * Owner-only moderation script for reviewing player reports and hiding abusive accounts.
 * Requires Firebase Admin SDK credentials via GOOGLE_APPLICATION_CREDENTIALS or emulator env.
 *
 * Defaults to DRY RUN — pass --apply to actually modify users/{uid}.hidden.
 *
 * Usage:
 *   node scripts/review_reports.js                      # list recent reports (read-only)
 *   node scripts/review_reports.js --limit 50           # limit reports printed
 *   node scripts/review_reports.js --hide <uid>         # dry-run hide check
 *   node scripts/review_reports.js --hide <uid> --apply # set users/{uid}.hidden = true
 *   node scripts/review_reports.js --unhide <uid> --apply
 */

const args = process.argv.slice(2);

function getArg(flag) {
  const idx = args.indexOf(flag);
  return idx >= 0 && idx + 1 < args.length ? args[idx + 1] : null;
}

const apply = args.includes('--apply');
const limit = Math.max(1, Math.min(200, Number(getArg('--limit') || 25)));
const hideUid = getArg('--hide');
const unhideUid = getArg('--unhide');

if (hideUid && unhideUid) {
  console.error('Error: pass only one of --hide or --unhide.');
  process.exit(1);
}

let admin;
try {
  admin = require('firebase-admin');
} catch {
  console.error(
    'firebase-admin is not installed. Run `npm install firebase-admin` in a private admin env ' +
      '(do not commit service-account keys to git).'
  );
  process.exit(1);
}

if (!admin.apps.length) {
  admin.initializeApp();
}

const db = admin.firestore();

async function listReports() {
  const snap = await db.collection('reports').limit(limit).get();
  if (snap.empty) {
    console.log('No reports found.');
    return;
  }
  console.log(`Found ${snap.size} report(s):`);
  snap.forEach((doc) => {
    const d = doc.data() || {};
    console.log(
      JSON.stringify({
        id: doc.id,
        targetUid: d.targetUid || null,
        reporterUid: d.reporterUid || null,
        reason: d.reason || null,
        createdAtMs: d.createdAtMs || null
      })
    );
  });
}

async function setHidden(uid, hidden) {
  const ref = db.collection('users').doc(uid);
  const snap = await ref.get();
  if (!snap.exists) {
    console.error(`User ${uid} not found.`);
    process.exit(1);
  }
  const current = snap.data() || {};
  console.log(
    `User ${uid} (${current.name || 'unknown'}): best=${current.best || 0}, ` +
      `current hidden=${Boolean(current.hidden)} -> next hidden=${hidden}`
  );
  if (!apply) {
    console.log('DRY RUN: no changes written. Re-run with --apply to commit.');
    return;
  }
  await ref.update({ hidden });
  console.log(`APPLIED: users/${uid}.hidden = ${hidden}`);
}

async function main() {
  if (hideUid) {
    await setHidden(hideUid, true);
  } else if (unhideUid) {
    await setHidden(unhideUid, false);
  } else {
    await listReports();
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
