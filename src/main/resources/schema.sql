CREATE TABLE IF NOT EXISTS user (
    id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password CHAR(40) NOT NULL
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
