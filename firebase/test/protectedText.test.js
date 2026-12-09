import { test } from 'node:test';
import { assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import { deleteField, doc, serverTimestamp, setDoc, updateDoc, writeBatch } from 'firebase/firestore';
import { account, seed } from './setup.js';

test('each participant opts in and only encrypted text can be written after activation', async () => {
  const alice = account('alice');
  const bob = account('bob');
  const chat = 'chats/alice_bob';
  const message = doc(alice, chat, 'messages', 'test');
  const clear = () => ({ senderId: 'alice', sentAt: serverTimestamp(), text: 'hello' });
  const encrypted = () => ({ senderId: 'alice', sentAt: serverTimestamp(), ciphertext: 'A'.repeat(65) });
  await assertFails(setDoc(doc(alice, chat), { members: ['alice', 'bob'], secureTextReady: { alice: true, bob: true } }));
  await seed(db => setDoc(doc(db, chat), { members: ['alice', 'bob'] }));
  await assertFails(updateDoc(doc(alice, chat), { 'secureTextReady.bob': true }));
  await assertSucceeds(updateDoc(doc(alice, chat), { 'secureTextReady.alice': true }));
  await assertSucceeds(setDoc(doc(alice, chat, 'messages', 'legacy'), clear()));
  await assertFails(setDoc(message, encrypted()));

  await assertSucceeds(updateDoc(doc(bob, chat), { 'secureTextReady.bob': true }));
  await assertFails(updateDoc(doc(bob, chat), { 'secureTextReady.bob': deleteField() }));
  await assertFails(setDoc(message, clear()));
  await assertFails(setDoc(message, { ...encrypted(), text: 'hello' }));
  await assertFails(setDoc(message, { ...encrypted(), replyTo: { preview: 'hello' } }));
  await assertFails(setDoc(message, { ...encrypted(), attachment: {} }));
  await assertFails(updateDoc(doc(alice, chat), { lastMessage: { text: 'hello' } }));

  const batch = writeBatch(alice);
  batch.set(message, encrypted());
  batch.update(doc(alice, chat), { lastMessage: { protected: true, senderId: 'alice', sentAt: serverTimestamp() } });
  await assertSucceeds(batch.commit());
  await assertFails(updateDoc(message, { text: 'replacement', editedAt: serverTimestamp() }));
  await assertSucceeds(updateDoc(message, { ciphertext: 'B'.repeat(65), editedAt: serverTimestamp() }));
  await assertFails(updateDoc(doc(alice, chat, 'messages', 'legacy'), { text: 'replacement', editedAt: serverTimestamp() }));
  await assertSucceeds(updateDoc(message, { ciphertext: deleteField(), editedAt: deleteField(), deletedAt: serverTimestamp() }));
});

test('only the author can migrate an existing text after protection is active', async () => {
  const alice = account('alice');
  const bob = account('bob');
  const chat = 'chats/alice_bob';
  const message = doc(alice, chat, 'messages', 'legacy');
  await seed(async db => {
    await setDoc(doc(db, chat), { members: ['alice', 'bob'], secureTextReady: { alice: true, bob: true } });
    await setDoc(doc(db, chat, 'messages', 'legacy'), {
      senderId: 'alice', sentAt: new Date(), text: 'hello', reactions: { bob: '👍' },
    });
  });
  const migration = { text: deleteField(), replyTo: deleteField(), ciphertext: 'A'.repeat(65) };
  await assertFails(updateDoc(doc(bob, chat, 'messages', 'legacy'), migration));
  await assertFails(updateDoc(message, { ...migration, reactions: {} }));
  await assertFails(updateDoc(message, { ciphertext: 'A'.repeat(65) }));
  await assertSucceeds(updateDoc(message, migration));
  await assertFails(updateDoc(message, { text: 'hello', ciphertext: deleteField() }));
});
