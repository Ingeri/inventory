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

   Visit `http://localhost:8081/inventory`. The script loads `.env`, builds the JAR, and starts the server on port 8081 by default, leaving port 8080 available for Java Blog. You can choose another port for one run with `./run.sh --port 8082`. Values in `.env` take priority over stale PORT values exported in your terminal.

## First site administrator

On the first app startup after applying the schema, the server creates a `SITE_ADMIN` if there is not one already. Set `SITE_ADMIN_USER` and a unique `SITE_ADMIN_PASSWORD` (12 or more characters) in `.env` before that first startup. If `SITE_ADMIN_PASSWORD` is empty or missing, the app generates a one-time password and prints it to the startup log. Save it and sign in with the configured/generated identifier. These settings do not change an existing site-admin account on later startups; use the admin account controls to manage business-admin accounts.

The site admin can create and manage business workspaces and business-admin accounts. Business admins can also create a workspace through the public **Create business account** signup, then create cashier accounts. Cashiers sign in as `business-slug@cashier-username`.

If you already have a site-admin row but no longer know its password, set `SITE_ADMIN_USER` and a new `SITE_ADMIN_PASSWORD` (12 or more characters) in `.env`, then run `./reset-site-admin.sh`. This intentionally replaces the existing site-admin login with the values in `.env` and does not start the web server.

## Reapplying or resetting the database

Reapply the schema with the `psql` command above to add any missing tables and indexes. The script is designed to be rerun and preserves existing inventory data by moving it into the `default` business.

To completely reset a **local database**, first back up any data you need. Then, while connected to `inventory` as its database owner, run `DROP SCHEMA public CASCADE; CREATE SCHEMA public;`, and apply `schema.sql` again. This deletes all businesses, users, inventory, and audit history in that database. Do not run this reset command against a database containing data you need to keep.

## Render

### Deploy with the Blueprint

1. Push this project to GitHub.
2. Create a PostgreSQL database in Render first. Keep it in the same region as the web service you will create. Copy both its internal and external connection strings.
3. Apply `schema.sql` before starting the web service. From a computer with `psql` installed, run:

   ```bash
   psql "<Render external database URL>" -f schema.sql
   ```

   The database must allow connections from your computer while applying the schema. Keep both connection strings private.
4. In Render, choose **New → Blueprint** and connect the repository. For `DATABASE_URL`, provide the database's **internal** connection string. Set `SITE_ADMIN_USER` and a unique `SITE_ADMIN_PASSWORD` of at least 12 characters when prompted. Render generates `SESSION_SECRET` and supplies `PORT` automatically.
5. When the deploy completes, open the service URL followed by `/inventory/`.

The app checks for its tables during startup, so apply the schema before the first service deploy. The Blueprint sets `/inventory/` as the service health check. To set up the web service from the Render dashboard instead, create a **Docker** web service with the repository root as its Docker context and `./Dockerfile` as its Dockerfile path. Set `DATABASE_URL`, `SESSION_SECRET`, `SITE_ADMIN_USER`, and `SITE_ADMIN_PASSWORD` before deploying, and apply the schema first as described above. The app binds to `0.0.0.0` on Render's injected `PORT`.

#### Troubleshooting: connection refused at `localhost:5432`

If startup logs show `Connection to localhost:5432 refused`, the service has no `DATABASE_URL` and is using the local development default. In the Render web service, open **Environment**, add `DATABASE_URL`, and set it to the PostgreSQL database's **internal** connection URL from the database's **Connect** page. Keep the web service and database in the same region. Save the change and redeploy. Do not use `localhost` for a separate Render database. If the next error says the schema is missing, apply `schema.sql` to this same database.

You can also use Render's `postgres://...` or `postgresql://...` connection URL as `DB_URL`; the app converts it to JDBC and reads the credentials from the URL. If using a JDBC-formatted `DB_URL`, set `DB_USER` and `DB_PASSWORD` separately.

### Build and run the container locally

Build the image from the project root:

```bash
docker build -t inventory:local .
```

For a local PostgreSQL server running on your computer, change `DB_URL` in `.env` to `jdbc:postgresql://host.docker.internal:5432/inventory`, then run:

```bash
docker run --rm --name inventory -p 8081:8081 --add-host=host.docker.internal:host-gateway --env-file .env inventory:local
```

Open `http://localhost:8081/inventory/`. The `.env` file is excluded from both Git and the Docker build context. Set the database to `host.docker.internal` only for this local container setup; Render uses its PostgreSQL connection string through `DATABASE_URL`.
