CREATE TABLE IF NOT EXISTS users (
                id TEXT PRIMARY KEY,
                email TEXT UNIQUE NOT NULL,
                password_hash TEXT NOT NULL,
                full_name TEXT NOT NULL,
                role TEXT NOT NULL DEFAULT 'USER',
                phone TEXT,
                created_at TEXT NOT NULL
            );

CREATE TABLE IF NOT EXISTS items (
                id TEXT PRIMARY KEY,
                type TEXT NOT NULL, -- 'LOST' or 'FOUND'
                title TEXT NOT NULL,
                category TEXT NOT NULL,
                description TEXT NOT NULL,
                location TEXT NOT NULL,
                item_date TEXT NOT NULL,
                image_url TEXT,
                status TEXT NOT NULL DEFAULT 'OPEN', -- 'OPEN', 'MATCHED', 'CLOSED'
                reporter_id TEXT NOT NULL,
                created_at TEXT NOT NULL,
                FOREIGN KEY(reporter_id) REFERENCES users(id) ON DELETE CASCADE
            );

CREATE TABLE IF NOT EXISTS matches (
                id TEXT PRIMARY KEY,
                lost_item_id TEXT NOT NULL,
                found_item_id TEXT NOT NULL,
                score REAL NOT NULL,
                breakdown TEXT,
                status TEXT NOT NULL DEFAULT 'PENDING', -- 'PENDING', 'APPROVED', 'REJECTED'
                admin_id TEXT,
                reviewed_at TEXT,
                created_at TEXT NOT NULL,
                FOREIGN KEY(lost_item_id) REFERENCES items(id) ON DELETE CASCADE,
                FOREIGN KEY(found_item_id) REFERENCES items(id) ON DELETE CASCADE,
                FOREIGN KEY(admin_id) REFERENCES users(id) ON DELETE SET NULL,
                UNIQUE(lost_item_id, found_item_id)
            );

CREATE TABLE IF NOT EXISTS chat_rooms (
                id TEXT PRIMARY KEY,
                match_id TEXT UNIQUE NOT NULL,
                lost_reporter_id TEXT NOT NULL,
                found_reporter_id TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'OPEN',
                dismissed_by TEXT,
                dismissed_at TEXT,
                resolve_lost_confirmed INTEGER NOT NULL DEFAULT 0,
                resolve_found_confirmed INTEGER NOT NULL DEFAULT 0,
                resolved_at TEXT,
                created_at TEXT NOT NULL,
                FOREIGN KEY(match_id) REFERENCES matches(id) ON DELETE CASCADE,
                FOREIGN KEY(lost_reporter_id) REFERENCES users(id) ON DELETE CASCADE,
                FOREIGN KEY(found_reporter_id) REFERENCES users(id) ON DELETE CASCADE
            );

CREATE TABLE IF NOT EXISTS messages (
                id TEXT PRIMARY KEY,
                chat_room_id TEXT NOT NULL,
                sender_id TEXT NOT NULL,
                content TEXT NOT NULL,
                attachment_url TEXT,
                attachment_type TEXT,
                attachment_name TEXT,
                created_at TEXT NOT NULL,
                FOREIGN KEY(chat_room_id) REFERENCES chat_rooms(id) ON DELETE CASCADE,
                FOREIGN KEY(sender_id) REFERENCES users(id) ON DELETE CASCADE
            );

CREATE TABLE IF NOT EXISTS complaints (
                id TEXT PRIMARY KEY,
                room_id TEXT NOT NULL REFERENCES chat_rooms(id) ON DELETE CASCADE,
                reporter_id TEXT NOT NULL REFERENCES users(id),
                reported_user_id TEXT REFERENCES users(id),
                source TEXT NOT NULL DEFAULT 'AUTOMATIC',
                category TEXT NOT NULL DEFAULT 'CHAT_DISMISSED',
                details TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'PENDING',
                admin_notes TEXT NOT NULL DEFAULT '',
                reviewed_by TEXT REFERENCES users(id),
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                UNIQUE(room_id, reporter_id)
            );

CREATE INDEX IF NOT EXISTS idx_complaints_status ON complaints(status);

CREATE INDEX IF NOT EXISTS idx_items_type_status ON items(type, status);

CREATE INDEX IF NOT EXISTS idx_items_reporter ON items(reporter_id);

CREATE INDEX IF NOT EXISTS idx_matches_status ON matches(status);

CREATE INDEX IF NOT EXISTS idx_messages_chat_room ON messages(chat_room_id);