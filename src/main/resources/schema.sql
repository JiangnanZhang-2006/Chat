CREATE TABLE IF NOT EXISTS user (
    id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password CHAR(40) NOT NULL,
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
    INDEX idx_message_from (from_username, to_username, time_ms),
    INDEX idx_message_to (to_username, from_username, time_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
