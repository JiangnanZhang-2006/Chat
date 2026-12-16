CREATE TABLE IF NOT EXISTS user (
    id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    avatar_color CHAR(7) NOT NULL DEFAULT '#3D5A80',
    avatar_mime VARCHAR(64) NULL,
    avatar_bytes MEDIUMBLOB NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS friend (
    username VARCHAR(64) NOT NULL,
    friend_username VARCHAR(64) NOT NULL,
    PRIMARY KEY (username, friend_username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS friend_request (
    from_username VARCHAR(64) NOT NULL,
    to_username VARCHAR(64) NOT NULL,
    PRIMARY KEY (from_username, to_username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS message (
    id VARCHAR(64) PRIMARY KEY,
    from_username VARCHAR(64) NOT NULL,
    to_username VARCHAR(64) NOT NULL,
    time_ms BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    body TEXT NOT NULL,
    filename VARCHAR(255) NULL,
    file_length BIGINT NULL,
    file_status VARCHAR(32) NULL,
    read_flag TINYINT NOT NULL DEFAULT 0,
    quote_id VARCHAR(64) NULL,
    quote_name VARCHAR(64) NULL,
    quote_text TEXT NULL,
    quote_gone TINYINT NOT NULL DEFAULT 0,
    piece_quotes TEXT NULL,
    INDEX idx_message_from (from_username, to_username, time_ms),
    INDEX idx_message_to (to_username, from_username, time_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS chat_group (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    owner_username VARCHAR(64) NOT NULL,
    disbanded TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_member (
    group_id VARCHAR(64) NOT NULL,
    username VARCHAR(64) NOT NULL,
    role VARCHAR(16) NOT NULL,
    joined_ms BIGINT NOT NULL,
    left_ms BIGINT NULL,
    hidden TINYINT NOT NULL DEFAULT 0,
    last_read_ms BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (group_id, username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_invite (
    group_id VARCHAR(64) NOT NULL,
    from_username VARCHAR(64) NOT NULL,
    to_username VARCHAR(64) NOT NULL,
    message_id VARCHAR(64) NOT NULL,
    PRIMARY KEY (group_id, to_username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_message (
    id VARCHAR(64) PRIMARY KEY,
    group_id VARCHAR(64) NOT NULL,
    from_username VARCHAR(64) NOT NULL,
    time_ms BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    body TEXT NOT NULL,
    target_username VARCHAR(64) NULL,
    quote_id VARCHAR(64) NULL,
    quote_name VARCHAR(64) NULL,
    quote_text TEXT NULL,
    quote_gone TINYINT NOT NULL DEFAULT 0,
    piece_quotes TEXT NULL,
    INDEX idx_group_message (group_id, time_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_read (
    message_id VARCHAR(64) NOT NULL,
    username VARCHAR(64) NOT NULL,
    PRIMARY KEY (message_id, username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_file (
    message_id VARCHAR(64) PRIMARY KEY,
    filename VARCHAR(255) NOT NULL,
    file_length BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS message_hide (
    username VARCHAR(64) NOT NULL,
    message_id VARCHAR(64) NOT NULL,
    PRIMARY KEY (username, message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_message_hide (
    username VARCHAR(64) NOT NULL,
    message_id VARCHAR(64) NOT NULL,
    PRIMARY KEY (username, message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS group_file_state (
    message_id VARCHAR(64) NOT NULL,
    username VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    PRIMARY KEY (message_id, username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
