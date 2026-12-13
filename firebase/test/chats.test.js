import { describe, test } from 'node:test';
import { assertFails, assertSucceeds } from '@firebase/rules-unit-testing';
import {
  addDoc, collection, deleteDoc, deleteField, doc, getDoc, getDocs, serverTimestamp, setDoc, Timestamp, updateDoc, writeBatch,
} from 'firebase/firestore';
import { account, seed } from './setup.js';

const CHAT = 'alice_bob';

const seedChat = () => seed((db) => setDoc(doc(db, `chats/${CHAT}`), { members: ['alice', 'bob'], updatedAt: Timestamp.now(), lastRead: {} }));

const message = (senderId, text = 'Привет') => ({ senderId, text, sentAt: serverTimestamp() });

describe('chats/{a_b}', () => {
  test('участник создаёт чат пары', async () => {
    await assertSucceeds(setDoc(doc(account('alice'), `chats/${CHAT}`), {
      members: ['alice', 'bob'], updatedAt: serverTimestamp(), lastRead: {},
    }));
  });

  test('id чата — отсортированная пара участников', async () => {
    const db = account('alice');
    await assertFails(setDoc(doc(db, 'chats/bob_alice'), { members: ['bob', 'alice'] }));
    await assertFails(setDoc(doc(db, 'chats/whatever'), { members: ['alice', 'bob'] }));
  });

  test('чужой паре чат не создать', async () => {
    await assertFails(setDoc(doc(account('mallory'), `chats/${CHAT}`), { members: ['alice', 'bob'] }));
  });

  test('в чате ровно два участника', async () => {
    await assertFails(setDoc(doc(account('alice'), 'chats/alice_bob_carol'), { members: ['alice', 'bob', 'carol'] }));
  });

  test('проверка «есть ли чат» до создания разрешена', async () => {
    await assertSucceeds(getDoc(doc(account('alice'), `chats/${CHAT}`)));
  });

  test('чат читают только участники', async () => {
    await seedChat();
    await assertSucceeds(getDoc(doc(account('bob'), `chats/${CHAT}`)));
    await assertFails(getDoc(doc(account('mallory'), `chats/${CHAT}`)));
  });

  test('участник обновляет lastMessage, updatedAt и свой lastRead', async () => {
    await seedChat();
    const ref = doc(account('alice'), `chats/${CHAT}`);
    await assertSucceeds(updateDoc(ref, { lastMessage: { text: 'Привет', senderId: 'alice' }, updatedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(ref, { 'lastRead.alice': serverTimestamp() }));
  });

  test('чужой lastRead менять нельзя', async () => {
    await seedChat();
    await assertFails(updateDoc(doc(account('alice'), `chats/${CHAT}`), { 'lastRead.bob': serverTimestamp() }));
  });

  test('участник ставит и снимает свою отметку «печатает…»', async () => {
    await seedChat();
    const ref = doc(account('alice'), `chats/${CHAT}`);
    await assertSucceeds(updateDoc(ref, { 'typing.alice': serverTimestamp() }));
    await assertSucceeds(updateDoc(ref, { 'typing.alice': deleteField() }));
  });

  test('пока стоит «печатает…», можно отметить прочитанным и включить таймер', async () => {
    await seedChat();
    const ref = doc(account('alice'), `chats/${CHAT}`);
    await assertSucceeds(updateDoc(ref, { 'typing.alice': serverTimestamp() }));
    await assertSucceeds(updateDoc(ref, { 'lastRead.alice': serverTimestamp() }));
    await assertSucceeds(updateDoc(ref, { ttl: 3600 }));
  });

  test('«печатает…» — только своё и только серверное время', async () => {
    await seedChat();
    const ref = doc(account('alice'), `chats/${CHAT}`);
    await assertFails(updateDoc(ref, { 'typing.bob': serverTimestamp() }));
    await assertFails(updateDoc(ref, { 'typing.alice': Timestamp.fromMillis(Date.now() + 3_600_000) }));
    await assertFails(updateDoc(ref, { 'typing.alice': true }));
  });

  test('состав чата не меняется', async () => {
    await seedChat();
    await assertFails(updateDoc(doc(account('alice'), `chats/${CHAT}`), { members: ['alice', 'mallory'] }));
  });

  test('посторонний чат не обновит', async () => {
    await seedChat();
    await assertFails(updateDoc(doc(account('mallory'), `chats/${CHAT}`), { updatedAt: serverTimestamp() }));
  });
});

describe('chats/{a_b}/messages/{id}', () => {
  test('участник отправляет сообщение вместе с lastMessage одним batch', async () => {
    await seedChat();
    const db = account('alice');
    const batch = writeBatch(db);
    batch.set(doc(collection(db, `chats/${CHAT}/messages`)), message('alice'));
    batch.update(doc(db, `chats/${CHAT}`), {
      lastMessage: { text: 'Привет', senderId: 'alice', sentAt: serverTimestamp() }, updatedAt: serverTimestamp(),
    });
    await assertSucceeds(batch.commit());
  });

  test('участники ставят, меняют и снимают только свою реакцию', async () => {
    await seedChat();
    const path = `chats/${CHAT}/messages/m1`;
    const alice = doc(account('alice'), path);
    const bob = doc(account('bob'), path);
    await assertSucceeds(setDoc(alice, message('alice')));
    await assertSucceeds(updateDoc(bob, { 'reactions.bob': '👍' }));
    await assertSucceeds(updateDoc(alice, { 'reactions.alice': '❤️' }));
    await assertFails(updateDoc(bob, { 'reactions.alice': deleteField() }));
    await assertFails(updateDoc(bob, { 'reactions.bob': 'unknown' }));
    await assertFails(updateDoc(doc(account('mallory'), path), { 'reactions.mallory': '🔥' }));
    for (const emoji of ['👍', '❤️', '😂', '🔥', '🥰', '😢', '😮', '👏', '😁', '🙏']) {
      await assertSucceeds(updateDoc(bob, { 'reactions.bob': emoji }));
    }
    await assertSucceeds(updateDoc(bob, { 'reactions.bob': deleteField() }));
    await assertSucceeds(updateDoc(alice, { text: deleteField(), reactions: deleteField(), deletedAt: serverTimestamp() }));
    await assertFails(updateDoc(bob, { 'reactions.bob': '👍' }));
  });

  test('сообщения читают только участники', async () => {
    await seedChat();
    await assertSucceeds(getDocs(collection(account('bob'), `chats/${CHAT}/messages`)));
    await assertFails(getDocs(collection(account('mallory'), `chats/${CHAT}/messages`)));
  });

  test('время реакции может поставить только её автор и только по часам сервера', async () => {
    await seedChat();
    const path = `chats/${CHAT}/messages/m1`;
    await assertSucceeds(setDoc(doc(account('alice'), path), message('alice')));
    const bob = doc(account('bob'), path);
    await assertFails(updateDoc(bob, { 'reactions.bob': '👍', 'reactionUpdates.bob': new Date(0) }));
    await assertFails(updateDoc(bob, { 'reactions.bob': '👍', 'reactionUpdates.alice': serverTimestamp() }));
    await assertSucceeds(updateDoc(bob, { 'reactions.bob': '👍', 'reactionUpdates.bob': serverTimestamp() }));
    await assertSucceeds(updateDoc(bob, { 'reactions.bob': deleteField(), 'reactionUpdates.bob': deleteField() }));
  });

  test('только участник может запустить эффект отдельного баклажана от своего имени', async () => {
    await seedChat();
    const path = `chats/${CHAT}/messages/emoji`;
    const alice = doc(account('alice'), path);
    const bob = doc(account('bob'), path);
    const tap = { 'eggplantTaps.bob': serverTimestamp() };
    await assertSucceeds(setDoc(alice, { ...message('alice'), text: ' 🍆️ ' }));
    await assertFails(updateDoc(bob, { 'eggplantTaps.alice': serverTimestamp() }));
    await assertFails(updateDoc(bob, { 'eggplantTaps.bob': new Date(0) }));
    await assertFails(updateDoc(doc(account('mallory'), path), { 'eggplantTaps.mallory': serverTimestamp() }));
    await assertSucceeds(updateDoc(bob, tap));
    await assertSucceeds(updateDoc(alice, { text: 'Ужин 🍆', editedAt: serverTimestamp() }));
    await assertFails(updateDoc(bob, tap));
    await assertSucceeds(updateDoc(alice, { text: deleteField(), editedAt: deleteField(), deletedAt: serverTimestamp() }));
    await assertFails(updateDoc(bob, tap));
  });

  test('нельзя писать от чужого имени', async () => {
    await seedChat();
    await assertFails(addDoc(collection(account('alice'), `chats/${CHAT}/messages`), message('bob')));
  });

  test('посторонний не пишет в чат', async () => {
    await seedChat();
    await assertFails(addDoc(collection(account('mallory'), `chats/${CHAT}/messages`), message('mallory')));
  });

  test('текст от 1 до 4000 символов', async () => {
    await seedChat();
    const messages = collection(account('alice'), `chats/${CHAT}/messages`);
    await assertFails(addDoc(messages, message('alice', '')));
    await assertFails(addDoc(messages, message('alice', 'x'.repeat(4001))));
    await assertSucceeds(addDoc(messages, message('alice', 'x'.repeat(4000))));
  });

  test('sentAt — только серверное время', async () => {
    await seedChat();
    await assertFails(addDoc(collection(account('alice'), `chats/${CHAT}/messages`), { ...message('alice'), sentAt: Timestamp.now() }));
  });

  test('лишние поля запрещены', async () => {
    await seedChat();
    await assertFails(addDoc(collection(account('alice'), `chats/${CHAT}/messages`), { ...message('alice'), edited: true }));
  });

  test('ответ на сообщение участника', async () => {
    await seedChat();
    const messages = collection(account('alice'), `chats/${CHAT}/messages`);
    await assertSucceeds(addDoc(messages, { ...message('alice'), replyTo: { id: 'm1', senderId: 'bob', preview: 'Как дела?' } }));
    await assertSucceeds(addDoc(messages, { ...message('alice'), replyTo: { id: 'm2', senderId: 'alice', preview: 'x'.repeat(100) } }));
  });

  test('ответ: автор исходного сообщения — участник чата', async () => {
    await seedChat();
    const messages = collection(account('alice'), `chats/${CHAT}/messages`);
    await assertFails(addDoc(messages, { ...message('alice'), replyTo: { id: 'm1', senderId: 'mallory', preview: 'Привет' } }));
  });

  test('ответ: превью от 1 до 100 символов', async () => {
    await seedChat();
    const messages = collection(account('alice'), `chats/${CHAT}/messages`);
    await assertFails(addDoc(messages, { ...message('alice'), replyTo: { id: 'm1', senderId: 'bob', preview: '' } }));
    await assertFails(addDoc(messages, { ...message('alice'), replyTo: { id: 'm1', senderId: 'bob', preview: 'x'.repeat(101) } }));
  });

  test('ответ: только поля id, senderId, preview', async () => {
    await seedChat();
    const messages = collection(account('alice'), `chats/${CHAT}/messages`);
    await assertFails(addDoc(messages, { ...message('alice'), replyTo: { id: 'm1', senderId: 'bob' } }));
    await assertFails(addDoc(messages, { ...message('alice'), replyTo: { id: 'm1', senderId: 'bob', preview: 'Привет', text: 'всё сообщение' } }));
    await assertFails(addDoc(messages, { ...message('alice'), replyTo: 'm1' }));
    await assertFails(addDoc(messages, { ...message('alice'), replyTo: { id: '', senderId: 'bob', preview: 'Привет' } }));
  });

  const seedMessage = (senderId = 'alice') =>
    seed((db) => setDoc(doc(db, `chats/${CHAT}/messages/m1`), { senderId, text: 'Привет', sentAt: Timestamp.now() }));

  test('автор исправляет своё сообщение', async () => {
    await seedChat();
    await seedMessage();
    const db = account('alice');
    const batch = writeBatch(db);
    batch.update(doc(db, `chats/${CHAT}/messages/m1`), { text: 'Привет!', editedAt: serverTimestamp() });
    batch.update(doc(db, `chats/${CHAT}`), { 'lastMessage.text': 'Привет!' });
    await assertSucceeds(batch.commit());
  });

  test('чужое сообщение не исправить', async () => {
    await seedChat();
    await seedMessage('bob');
    await assertFails(updateDoc(doc(account('alice'), `chats/${CHAT}/messages/m1`), { text: 'Подмена', editedAt: serverTimestamp() }));
  });

  test('правка меняет только текст, с серверным временем', async () => {
    await seedChat();
    await seedMessage();
    const ref = doc(account('alice'), `chats/${CHAT}/messages/m1`);
    await assertFails(updateDoc(ref, { text: 'Без отметки' }));
    await assertFails(updateDoc(ref, { text: 'Своё время', editedAt: Timestamp.now() }));
    await assertFails(updateDoc(ref, { text: '', editedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref, { text: 'x', editedAt: serverTimestamp(), sentAt: serverTimestamp() }));
    await assertFails(updateDoc(ref, { text: 'x', editedAt: serverTimestamp(), senderId: 'bob' }));
  });

  const softDelete = { text: deleteField(), replyTo: deleteField(), editedAt: deleteField(), deletedAt: serverTimestamp() };

  test('автор помечает своё сообщение удалённым', async () => {
    await seedChat();
    await seedMessage();
    const db = account('alice');
    const batch = writeBatch(db);
    batch.update(doc(db, `chats/${CHAT}/messages/m1`), softDelete);
    batch.update(doc(db, `chats/${CHAT}`), { lastMessage: deleteField() });
    await assertSucceeds(batch.commit());
  });

  test('чужое сообщение не пометить удалённым', async () => {
    await seedChat();
    await seedMessage('bob');
    await assertFails(updateDoc(doc(account('alice'), `chats/${CHAT}/messages/m1`), softDelete));
    await assertFails(updateDoc(doc(account('mallory'), `chats/${CHAT}/messages/m1`), softDelete));
  });

  test('удалённое сообщение теряет текст и ответ, с серверным временем', async () => {
    await seedChat();
    await seedMessage();
    const ref = doc(account('alice'), `chats/${CHAT}/messages/m1`);
    await assertFails(updateDoc(ref, { deletedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref, { ...softDelete, deletedAt: Timestamp.now() }));
    await assertFails(updateDoc(ref, { ...softDelete, sentAt: serverTimestamp() }));
  });

  test('удалённое сообщение нельзя исправить или восстановить', async () => {
    await seedChat();
    await seed((db) => setDoc(doc(db, `chats/${CHAT}/messages/m1`), { senderId: 'alice', sentAt: Timestamp.now(), deletedAt: Timestamp.now() }));
    const ref = doc(account('alice'), `chats/${CHAT}/messages/m1`);
    await assertFails(updateDoc(ref, { text: 'Снова тут', editedAt: serverTimestamp() }));
    await assertFails(updateDoc(ref, { deletedAt: serverTimestamp() }));
  });

  test('автор удаляет своё сообщение', async () => {
    await seedChat();
    await seedMessage();
    await assertSucceeds(deleteDoc(doc(account('alice'), `chats/${CHAT}/messages/m1`)));
  });

  test('чужое сообщение не удалить', async () => {
    await seedChat();
    await seedMessage('bob');
    await assertFails(deleteDoc(doc(account('alice'), `chats/${CHAT}/messages/m1`)));
    await assertFails(deleteDoc(doc(account('mallory'), `chats/${CHAT}/messages/m1`)));
  });
});

describe('исчезающие сообщения', () => {
  const MESSAGES = `chats/${CHAT}/messages`;

  test('участник включает и выключает таймер, только час, день или неделя', async () => {
    await seedChat();
    const ref = doc(account('bob'), `chats/${CHAT}`);
    await assertSucceeds(updateDoc(ref, { ttl: 86400 }));
    await assertSucceeds(updateDoc(ref, { ttl: deleteField() }));
    await assertFails(updateDoc(ref, { ttl: 5 }));
    await assertFails(updateDoc(ref, { ttl: '3600' }));
  });

  test('сообщение с ttl отправляется вместе с lastMessage', async () => {
    await seedChat();
    const db = account('alice');
    const batch = writeBatch(db);
    batch.set(doc(collection(db, MESSAGES)), { senderId: 'alice', text: 'пуф', sentAt: serverTimestamp(), ttl: 3600 });
    batch.update(doc(db, `chats/${CHAT}`), {
      lastMessage: { text: 'пуф', senderId: 'alice', sentAt: serverTimestamp(), ttl: 3600 }, updatedAt: serverTimestamp(),
    });
    await assertSucceeds(batch.commit());
    await assertFails(addDoc(collection(db, MESSAGES), { senderId: 'alice', text: 'x', sentAt: serverTimestamp(), ttl: 60 }));
  });

  test('чужое исчезнувшее сообщение стирает любой участник, неистёкшее — нет', async () => {
    await seedChat();
    const old = Timestamp.fromMillis(Date.now() - 2 * 3_600_000);
    await seed(async (db) => {
      await setDoc(doc(db, `${MESSAGES}/gone`), { senderId: 'alice', text: 'был', sentAt: old, ttl: 3600 });
      await setDoc(doc(db, `${MESSAGES}/alive`), { senderId: 'alice', text: 'есть', sentAt: Timestamp.now(), ttl: 3600 });
      await setDoc(doc(db, `${MESSAGES}/plain`), { senderId: 'alice', text: 'навсегда', sentAt: old });
    });
    const bob = account('bob');
    await assertSucceeds(deleteDoc(doc(bob, `${MESSAGES}/gone`)));
    await assertFails(deleteDoc(doc(bob, `${MESSAGES}/alive`)));
    await assertFails(deleteDoc(doc(bob, `${MESSAGES}/plain`)));
    await assertFails(deleteDoc(doc(account('eve'), `${MESSAGES}/gone`)));
  });

  test('при удалении у обоих ttl сохраняется', async () => {
    await seedChat();
    await seed((db) => setDoc(doc(db, `${MESSAGES}/m`), { senderId: 'alice', text: 'а', sentAt: Timestamp.now(), ttl: 3600 }));
    const ref = doc(account('alice'), `${MESSAGES}/m`);
    await assertFails(updateDoc(ref, { text: deleteField(), ttl: deleteField(), deletedAt: serverTimestamp() }));
    await assertSucceeds(updateDoc(ref, { text: deleteField(), deletedAt: serverTimestamp() }));
  });
});


describe('interactive emoji inbox', () => {
  test('pepper and peach interactions are allowed for standalone emoji', async () => {
    await seedChat();
    for (const [id, emoji] of Object.entries({ pepper: '🌶', pepperEmoji: '🌶️', peach: '🍑', peachEmoji: '🍑️' })) {
      await assertSucceeds(setDoc(doc(account('alice'), `chats/${CHAT}/messages/${id}`), message('alice', emoji)));
      await assertSucceeds(setDoc(doc(account('alice'), `users/bob/emojiInteractions/${id}`), {
        chatId: CHAT, messageId: id, senderId: 'alice', createdAt: serverTimestamp(),
      }));
    }
  });

  test('only participants enqueue valid message events and only recipient reads or deletes', async () => {
    await seedChat();
    await assertSucceeds(setDoc(doc(account('alice'), `chats/${CHAT}/messages/emoji`), message('alice', '❤️')));
    const alice = doc(account('alice'), 'users/bob/emojiInteractions/e1');
    const bob = doc(account('bob'), 'users/bob/emojiInteractions/e1');
    const event = { chatId: CHAT, messageId: 'emoji', senderId: 'alice', createdAt: serverTimestamp() };
    await assertSucceeds(setDoc(alice, event));
    await assertFails(getDoc(alice));
    await assertSucceeds(getDoc(bob));
    await assertFails(deleteDoc(alice));
    await assertSucceeds(deleteDoc(bob));
    await assertFails(setDoc(doc(account('mallory'), 'users/bob/emojiInteractions/e2'), { ...event, senderId: 'mallory' }));
    await assertFails(setDoc(doc(account('alice'), 'users/alice/emojiInteractions/e3'), event));
    await assertFails(setDoc(doc(account('alice'), 'users/bob/emojiInteractions/e4'), { ...event, messageId: 'missing' }));
    await assertFails(setDoc(doc(account('alice'), 'users/bob/emojiInteractions/e5'), { ...event, senderId: 'bob' }));
  });

  test('text, attachments and deleted or expired messages cannot generate events', async () => {
    await seedChat();
    await seed(async (db) => {
      for (const [id, data] of Object.entries({
        text: { text: 'hello' },
        deleted: { text: '🔥', deletedAt: Timestamp.now() },
        expired: { text: '🔥', ttl: 1, sentAt: Timestamp.fromMillis(Date.now() - 10000) },
        attachment: { text: '🔥', attachment: { type: 'photo' } },
      })) await setDoc(doc(db, `chats/${CHAT}/messages/${id}`), { senderId: 'alice', sentAt: Timestamp.now(), ...data });
    });
    for (const id of ['text', 'deleted', 'expired', 'attachment']) {
      await assertFails(setDoc(doc(account('alice'), `users/bob/emojiInteractions/${id}`), {
        chatId: CHAT, messageId: id, senderId: 'alice', createdAt: serverTimestamp(),
      }));
    }
  });
});

test('multiple emoji activations remain queued independently until recipient acknowledges them', async () => {
  await seedChat();
  await assertSucceeds(setDoc(doc(account('alice'), `chats/${CHAT}/messages/queue`), message('alice', '🤣')));
  const inbox = 'users/bob/emojiInteractions';
  for (const id of ['queued1', 'queued2', 'queued3']) {
    await assertSucceeds(setDoc(doc(account('alice'), `${inbox}/${id}`), {
      chatId: CHAT, messageId: 'queue', senderId: 'alice', createdAt: serverTimestamp(),
    }));
  }
  const before = await assertSucceeds(getDocs(collection(account('bob'), inbox)));
  const queued = before.docs.filter((entry) => entry.id.startsWith('queued'));
  if (queued.length !== 3) throw new Error(`Expected three queued events, got ${queued.length}`);
  await assertSucceeds(deleteDoc(doc(account('bob'), `${inbox}/queued1`)));
  await assertSucceeds(getDoc(doc(account('bob'), `${inbox}/queued2`)));
  await assertSucceeds(getDoc(doc(account('bob'), `${inbox}/queued3`)));
});
