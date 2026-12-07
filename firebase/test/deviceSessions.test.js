import { test } from 'node:test';
import { assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, writeBatch } from 'firebase/firestore';
import { account, env, seed } from './setup.js';

const alice = 'users/alice';
const phoneSession = 'phone-session-0123456789abcdef';
const laptopSession = 'laptop-session-0123456789abcdef';

function device(id, sessionId) {
  return env.authenticatedContext('alice', {
    firebase: { sign_in_provider: 'custom' },
    ghostlink_device: id,
    ghostlink_session: sessionId,
  }).firestore();
}

test('revoking one bound session preserves another and blocks legacy account tokens', async () => {
  await seed(async (db) => {
    await setDoc(doc(db, alice), { name: 'Alice' });
    await setDoc(doc(db, 'deviceSessionPolicies/alice'), {});
    await setDoc(doc(db, `${alice}/deviceSessions/phone`), { sessionId: phoneSession });
    await setDoc(doc(db, `${alice}/deviceSessions/laptop`), { sessionId: laptopSession });
  });
  const phone = device('phone', phoneSession);
  const laptop = device('laptop', laptopSession);
  await assertSucceeds(getDoc(doc(phone, alice)));
  await assertSucceeds(getDoc(doc(laptop, alice)));
  await assertFails(getDoc(doc(account('alice'), alice)));
  await assertFails(getDoc(doc(device('phone', laptopSession), alice)));
  const batch = writeBatch(laptop);
  batch.delete(doc(laptop, `${alice}/deviceSessions/phone`));
  batch.delete(doc(laptop, `${alice}/devices/phone`));
  await assertSucceeds(batch.commit());
  await assertFails(getDoc(doc(phone, alice)));
  await assertFails(getDoc(doc(phone, 'sessionCutoffs/alice')));
  await assertSucceeds(getDoc(doc(laptop, alice)));
  await assertSucceeds(getDoc(doc(laptop, 'sessionCutoffs/alice')));
  await assertFails(setDoc(doc(laptop, `${alice}/deviceSessions/phone`), { sessionId: phoneSession }));
  await seed(db => setDoc(doc(db, `${alice}/deviceSessions/phone`), { sessionId: 'new-session-0123456789abcdef' }));
  await assertFails(getDoc(doc(phone, alice)));
});

test('only fresh password sign-in can read an enrollment policy', async () => {
  await seed(db => setDoc(doc(db, 'deviceSessionPolicies/alice'), {}));
  const now = Math.floor(Date.now() / 1000) - 1;
  const password = (uid, authTime) => env.authenticatedContext(uid, {
    auth_time: authTime, firebase: { sign_in_provider: 'password' },
  }).firestore();
  await assertSucceeds(getDoc(doc(password('alice', now), 'deviceSessionPolicies/alice')));
  await assertFails(getDoc(doc(password('alice', now - 65), 'deviceSessionPolicies/alice')));
  await assertFails(getDoc(doc(password('bob', now), 'deviceSessionPolicies/alice')));
  await assertFails(getDoc(doc(device('phone', phoneSession), 'deviceSessionPolicies/alice')));
  await assertFails(setDoc(doc(password('alice', now), 'deviceSessionPolicies/alice'), {}));
});
