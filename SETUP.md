# Stockroom setup

## Local PostgreSQL

1. Create a PostgreSQL database named `inventory` and a database user that can create and update tables in it.
2. Copy `.env.example` to `.env` and set `DB_URL`, `DB_USER`, and `DB_PASSWORD`. Keep `.env` private; it is ignored by Git.
3. Apply the schema (it also upgrades the earlier single-business inventory tables and assigns their rows to the `default` business):

   ```bash
   psql -h localhost -U "$DB_USER" -d inventory -f schema.sql
   ```

4. Start the app:

   ```bash
   ./run.sh
   ```

   Visit `http://localhost:8080/inventory`. The script loads `.env`, builds the JAR, and starts the server. If port 8080 is occupied, stop the process using it or run `PORT=8081 ./run.sh`.

## First site administrator

On the first app startup after applying the schema, the server creates a `SITE_ADMIN` if there is not one already. Set `SITE_ADMIN_USER` and a unique `SITE_ADMIN_PASSWORD` (12 or more characters) in `.env` before that first startup. If `SITE_ADMIN_PASSWORD` is empty or missing, the app generates a one-time password and prints it to the startup log. Save it and sign in with the configured/generated identifier. These settings do not change an existing site-admin account on later startups; use the admin account controls to manage business-admin accounts.

The site admin creates business workspaces and business-admin accounts. A business admin can then create cashier accounts. Cashiers sign in as `business-slug@cashier-username`.

## Reapplying or resetting the database

Reapply the schema with the `psql` command above to add any missing tables and indexes. The script is designed to be rerun and preserves existing inventory data by moving it into the `default` business.

To completely reset a **local database**, first back up any data you need. Then, while connected to `inventory` as its database owner, run `DROP SCHEMA public CASCADE; CREATE SCHEMA public;`, and apply `schema.sql` again. This deletes all businesses, users, inventory, and audit history in that database. Do not run this reset command against a database containing data you need to keep.

## Render

Apply `schema.sql` to the Render PostgreSQL database, configure `DATABASE_URL`, `SITE_ADMIN_USER`, and `SITE_ADMIN_PASSWORD` in the web service environment, then deploy the Docker service. Render supplies `PORT` automatically.
