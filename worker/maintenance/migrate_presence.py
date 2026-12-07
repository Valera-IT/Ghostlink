"""Remove legacy presence fields from public profiles during rollout."""
import argparse

from rotate import project_clients


def migrate(db, apply):
    from google.cloud import firestore

    count = 0
    for snapshot in db.collection('users').select(['online', 'lastSeen']).stream():
        fields = snapshot.to_dict()
        obsolete = {field: firestore.DELETE_FIELD for field in ('online', 'lastSeen') if field in fields}
        if not obsolete:
            continue
        if apply:
            # A field update preserves profile changes made while the scan was running.
            snapshot.reference.update(obsolete)
        count += 1
    print(f'{db.project}: {count} legacy profiles')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    _, clients = project_clients()
    for client in clients.values():
        migrate(client, args.apply)
