import { test } from 'node:test';
import { assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, updateDoc, writeBatch } from 'firebase/firestore';
import { account, anonymous } from './setup.js';

const identity = 'historyIdentities/alice';
const backup = 'historyBackups/alice';
const publicKey = 'A'.repeat(87);
const envelope = 'B'.repeat(214);

test('history keys are published atomically and backups belong to the owner', async () => {
  const owner = account('alice');
  const stranger = account('bob');
  await assertFails(setDoc(doc(owner, identity), { version: 1, publicKey }));
  await assertFails(setDoc(doc(owner, backup), { version: 1, envelope }));

  const batch = writeBatch(owner);
  batch.set(doc(owner, identity), { version: 1, publicKey });
  batch.set(doc(owner, backup), { version: 1, envelope });
  await assertSucceeds(batch.commit());

  await assertSucceeds(getDoc(doc(stranger, identity)));
  await assertFails(getDoc(doc(anonymous('temp'), identity)));
  await assertFails(getDoc(doc(stranger, backup)));
  await assertSucceeds(getDoc(doc(owner, backup)));
  await assertFails(updateDoc(doc(owner, identity), { publicKey }));
  await assertFails(updateDoc(doc(stranger, backup), { envelope }));
  await assertSucceeds(updateDoc(doc(owner, backup), { envelope }));
});
