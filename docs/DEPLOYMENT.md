# Deployment

The app runs from the `Dockerfile` on any host that runs containers. It reads its port from `PORT`.

**Database settings:** set `DB_URL` (a **JDBC** URL: `jdbc:postgresql://HOST:PORT/DB`), `DB_USERNAME` and `DB_PASSWORD`. If those aren't set, the app reads the standard `PGHOST`, `PGDATABASE`, `PGUSER` and `PGPASSWORD` variables instead, which Vercel's Neon integration fills in for you.

| Variable | Required | What it is |
|---|---|---|
| `JWT_SECRET` | yes | Base64 value of at least 32 bytes. PowerShell: `[Convert]::ToBase64String((1..32 \| ForEach-Object { Get-Random -Maximum 256 }))` |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | for the Admin pages | The admin account, created at startup. Use a long password that you don't use anywhere else. |
| `DEMO_TIMEZONE` | no (default `UTC`) | Demo showtimes are scheduled at local times in this zone, e.g. `America/Vancouver` |
| `DEMO_DATA` | no (default `true`) | Set `false` to start with an empty cinema |

## Vercel + Neon

Vercel builds the `Dockerfile` with its Container runtime (in beta as of Dec 2026, available on the free Hobby plan). Neon provides a free PostgreSQL database.

1. On vercel.com, click **Add New → Project** and import this GitHub repo. Vercel detects the Dockerfile and selects the **Container** preset.
2. Under **Environment Variables**, add `PORT` = `8080` plus the variables in the table above.
3. Click **Deploy**. The first deploy fails because there's no database yet. That's expected.
4. In the project, open **Storage → Create Database → Neon**, pick the region closest to the app (Vercel's default is Washington, D.C., so **US East**) and connect it to the project. This adds the `PG*` variables automatically.
5. Open **Deployments**, click **⋯** on the latest one, then **Redeploy**.

On the first start, the app creates the tables (Flyway) and fills the next 7 days with demo showtimes. That takes a little longer than later starts.

Things to know about the free setup:
- Vercel scales the app to zero after about 5 minutes without visitors. The next visitor waits several seconds while Spring Boot starts up again.
- Neon's Free plan includes 1 GB of storage per project and suspends the database when the monthly compute allowance runs out. A demo stays far below both.
