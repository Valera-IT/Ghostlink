"""Remove expired chat messages even when no client has the chat open."""
import argparse
from datetime import datetime, timedelta, timezone

TTL_SECONDS = (3600, 86400, 604800)
PAGE_SIZE = 100
MAX_PAGES = 10


def matches_preview(preview, message):
    return bool(preview) and all(
        preview.get(field) == message.get(field) for field in ('senderId', 'sentAt', 'ttl')
    )


def expire_messages(db, now, apply):
    from google.cloud import firestore

    @firestore.transactional
    def expire_one(transaction, ref, cutoff, ttl):
        snapshot = ref.get(transaction=transaction)
        if not snapshot.exists:
            return
        message = snapshot.to_dict()
        sent_at = message.get('sentAt')
        if message.get('ttl') != ttl or sent_at is None or sent_at > cutoff:
            return
        chat = ref.parent.parent
        parent = chat.get(transaction=transaction)
        if parent.exists and matches_preview(parent.to_dict().get('lastMessage'), message):
            transaction.update(chat, {'lastMessage': firestore.DELETE_FIELD})
        transaction.delete(ref)

    @firestore.transactional
    def clear_preview(transaction, ref, cutoff, ttl):
        snapshot = ref.get(transaction=transaction)
        preview = (snapshot.to_dict() or {}).get('lastMessage') or {}
        sent_at = preview.get('sentAt')
        if preview.get('ttl') == ttl and sent_at is not None and sent_at <= cutoff:
            transaction.update(ref, {'lastMessage': firestore.DELETE_FIELD})

    for ttl in TTL_SECONDS:
        cutoff = now - timedelta(seconds=ttl)
        # A client may already have deleted the message, leaving only its chat preview.
        clean_query(db, db.collection_group('messages'), 'ttl', 'sentAt', expire_one, ttl, cutoff, apply)
        clean_query(db, db.collection('chats'), 'lastMessage.ttl', 'lastMessage.sentAt', clear_preview, ttl, cutoff, apply)


def clean_query(db, collection, ttl_field, time_field, cleanup, ttl, cutoff, apply):
    from google.cloud.firestore_v1.base_query import FieldFilter

    query = (
        collection.where(filter=FieldFilter(ttl_field, '==', ttl))
        .where(filter=FieldFilter(time_field, '<=', cutoff))
        .order_by(time_field)
        .limit(PAGE_SIZE)
    )
    cursor = None
    count = 0
    for _ in range(MAX_PAGES):
        page = list((query.start_after(cursor) if cursor else query).stream())
        for snapshot in page:
            if apply:
                cleanup(db.transaction(), snapshot.reference, cutoff, ttl)
        count += len(page)
        if len(page) < PAGE_SIZE:
            break
        cursor = page[-1]
    print(f'{db.project} {time_field} TTL={ttl}: {count} candidates')


if __name__ == '__main__':
    from rotate import project_clients

    parser = argparse.ArgumentParser()
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    _, clients = project_clients()
    now = datetime.now(timezone.utc)
    for client in clients.values():
        expire_messages(client, now, args.apply)
