# MySQL

```yaml
database:
  type: mysql
  mysql:
    host: "127.0.0.1"
    port: 3306
    database: "yuhaskins"
    username: "yuhaskins"
    password: "${YUHASKINS_DB_PASSWORD}"
    properties: "useSSL=false&characterEncoding=utf8&serverTimezone=UTC"
  pool:
    maximum-pool-size: 8
    minimum-idle: 2
```

Setup checklist:

1. Create the database (`CREATE DATABASE yuhaskins DEFAULT CHARACTER SET utf8mb4;`).
2. Create a user with rights on that database only.
3. Use the same `table-prefix` on every YuhaSkins instance that shares the database
   (Paper backends and Velocity).
4. Keep `useSSL=false` for local networks; prefer TLS for remote databases by adding
   it to `properties`.

Differences from SQLite/MySQL: `INSERT IGNORE` for content-addressed upserts, inline
index definitions, `TEXT` columns for payloads. Transactions are used for selection
writes; DDL/migrations are recorded step-by-step (MySQL DDL is not transactional).

## Verification

`MysqlRepositoryTest` runs the same repository contract as SQLite against a real
MySQL 8.4 container through Testcontainers. It is skipped automatically when Docker
is unavailable and runs in CI (`./gradlew :storage:test`). Not yet executed in the
development sandbox — see `plans/testing-plan.md`.
