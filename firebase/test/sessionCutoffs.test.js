import { test } from 'node:test';
import { assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { deleteDoc, doc, getDoc, serverTimestamp, setDoc, Timestamp } from 'firebase/firestore';
import { env, seed } from './setup.js';

function session(uid, authTime) {
  return env.authenticatedContext(uid, {
    auth_time: authTime, firebase: { sign_in_provider: 'password' },
  }).firestore();
}

test('revoking sessions blocks already issued tokens from reading data and resetting the cutoff', async () => {
  const seconds = Math.floor(Date.now() / 1000);
  const old = session('alice', seconds - 5);
  const current = session('alice', seconds);
  await seed(db => setDoc(doc(db, 'users/alice'), { name: 'Alice' }));
  await assertSucceeds(getDoc(doc(old, 'users/alice')));
  await assertFails(setDoc(doc(old, 'sessionCutoffs/bob'), { revokedAt: serverTimestamp(), minAuthTime: seconds - 5 }));
  await assertFails(setDoc(doc(old, 'sessionCutoffs/alice'), { revokedAt: Timestamp.fromMillis(0) }));
  await assertFails(setDoc(doc(current, 'sessionCutoffs/alice'), { revokedAt: serverTimestamp(), minAuthTime: seconds - 5 }));
  await assertSucceeds(setDoc(doc(current, 'sessionCutoffs/alice'), { revokedAt: serverTimestamp(), minAuthTime: seconds }));
  await assertFails(getDoc(doc(old, 'users/alice')));
  await assertFails(setDoc(doc(old, 'sessionCutoffs/alice'), { revokedAt: serverTimestamp(), minAuthTime: seconds - 5 }));
  await assertSucceeds(getDoc(doc(current, 'users/alice')));
  await assertFails(deleteDoc(doc(current, 'sessionCutoffs/alice')));
});
