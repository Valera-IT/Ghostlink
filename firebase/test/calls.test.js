import { test } from 'node:test';
import { assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { collection, deleteDoc, doc, getDocs, query, serverTimestamp, setDoc, updateDoc, where } from 'firebase/firestore';
import { account, seed } from './setup.js';

const call = uid => doc(account(uid), 'calls/c1');
const invite = () => ({ caller: 'a', callee: 'b', chat: 'a_b', created: serverTimestamp(), state: 'ringing', offer: 'offer' });
const accept = { state: 'accepted', device: 'phone', answer: 'answer' };

test('direct call is visible to recipient and can be answered once', async () => {
  await seed(db => setDoc(doc(db, 'chats/a_b'), { members: ['a', 'b'] }));
  await assertSucceeds(setDoc(call('a'), invite()));
  await assertSucceeds(getDocs(query(collection(account('b'), 'calls'), where('callee', '==', 'b'), where('state', '==', 'ringing'))));
  await assertFails(updateDoc(call('a'), accept));
  await assertFails(deleteDoc(call('c')));
  await assertSucceeds(updateDoc(call('b'), accept));
  await assertFails(updateDoc(call('b'), { ...accept, device: 'other' }));
  await assertSucceeds(deleteDoc(call('a')));
});

test('invites require a direct chat and its actual participants', async () => {
  await seed(db => setDoc(doc(db, 'chats/a_b'), { members: ['a', 'b'] }));
  await assertFails(setDoc(call('a'), { ...invite(), callee: 'c' }));
  await assertFails(setDoc(call('c'), invite()));
  await seed(db => setDoc(doc(db, 'chats/a_b'), { members: ['a', 'b'], type: 'group' }));
  await assertFails(setDoc(call('a'), invite()));
});

test('expired invitations cannot be answered', async () => {
  await seed(db => setDoc(doc(db, 'calls/c1'), { ...invite(), created: new Date(0) }));
  await assertFails(updateDoc(call('b'), accept));
});
