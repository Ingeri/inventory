# Stockroom Inventory

A Java 17 and PostgreSQL inventory management app with a plain HTML, CSS, and JavaScript interface. It supports site administrators, business administrators, and cashiers.

## Features

- Manage businesses, business administrators, and cashiers.
- Track inventory items, categories, suppliers, reorder levels, and prices.
- Record stock-in and stock-out operations with optional payment and contact details.
- Review login history, activity, and cashier reports.
- Responsive role-based portal with search, sorting, and paginated tables.

## Requirements

- Java 17 or later and Maven
- PostgreSQL
- Docker (optional)

## Run locally

1. Create a PostgreSQL database named `inventory` and a database user with permission to create and update tables.
2. Copy `.env.example` to `.env` and set the database credentials and site-admin login. Keep `.env` private; it is ignored by Git.

   ```bash
   cp .env.example .env
   ```

3. Apply the schema. For the example local database, run:

   ```bash
   psql -h localhost -U campus_ride_user -d inventory -f schema.sql
   ```

   If you use another database user, replace `campus_ride_user` with that username.
4. Build and start the app:

   ```bash
   ./run.sh
   ```

5. Open [http://localhost:8081/inventory/](http://localhost:8081/inventory/).

The first startup creates the site-admin account using `SITE_ADMIN_USER` and `SITE_ADMIN_PASSWORD`. Set a unique password of at least 12 characters before starting. See [SETUP.md](SETUP.md) for password recovery and database instructions.

## Run with Docker

Build the image:

```bash
docker build -t inventory:local .
```

For PostgreSQL running on your computer, set `DB_URL` in `.env` to `jdbc:postgresql://host.docker.internal:5432/inventory`, then run:

```bash
docker run --rm --name inventory -p 8081:8081 \
  --add-host=host.docker.internal:host-gateway \
  --env-file .env inventory:local
```

Open [http://localhost:8081/inventory/](http://localhost:8081/inventory/). The container reads `PORT`, `DATABASE_URL`, or `DB_URL`/`DB_USER`/`DB_PASSWORD` from its environment.

## Deploy to Render

This repository includes a [Render Blueprint](render.yaml) and a multi-stage [Dockerfile](Dockerfile).

1. Push the repository to GitHub.
2. Create a Render PostgreSQL database and apply `schema.sql` using its external connection URL **before deploying the web service**. The app requires the schema at startup.
3. In Render, create a Blueprint from this repository. Provide the database's internal connection URL as `DATABASE_URL`, plus `SITE_ADMIN_USER` and a unique `SITE_ADMIN_PASSWORD` of at least 12 characters.
4. Render generates `SESSION_SECRET` and supplies `PORT`. After deployment, open the service URL at `/inventory/`.

See [SETUP.md](SETUP.md) for the full Render instructions and database commands. Never commit database URLs, passwords, or `.env` files.

## Project files

- `src/main/java/` — Java HTTP server, API, database access, and authentication
- `src/main/resources/public/` — frontend pages, styles, and scripts
- `schema.sql` — PostgreSQL schema and starter data
- `Dockerfile` — multi-stage Java image build
- `render.yaml` — Render web service configuration
