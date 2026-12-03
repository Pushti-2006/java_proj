# java_proj - CampusFinder in Java

CampusFinder now has a **Java backend**. Java serves the original website and handles accounts, reports, uploads, the 50-feature ML model, private chat, complaints, administrator review, drafts, CSV export, logging and handover confirmation.

**Python is not required to build, run or test this version.** The current project contains no Python source, server or process bridge. The original browser interface remains HTML, CSS and JavaScript.

## Run on Windows

Install a **JDK version 17 or newer**, then run:

```powershell
.\Start.cmd
```

Open **http://127.0.0.1:8000/**. The launcher recognizes JAVA_HOME, Java on PATH, or the JDK bundled with the VS Code Java extension. It builds/tests with the included Apache Maven Wrapper and starts Java. First-time setup needs internet access for dependencies. `Start.cmd` also works when PowerShell script execution is disabled.

```powershell
# Optional port and data folder:
.\Start.cmd -Port 8001 -DataDirectory C:\CampusFinderData
```

## Maven and macOS/Linux

```sh
./mvnw clean package
java --enable-native-access=ALL-UNNAMED -jar target/campusfinder.jar
```

On Windows use `mvnw.cmd` instead of `./mvnw`. `start.sh` builds and starts the server on macOS/Linux. The server binds to 127.0.0.1 for local demonstrations. Set PORT and CAMPUSFINDER_DATA before running the JAR to change its port/data folder. `.env.example` documents them; .env files are not automatically loaded.

## Original demo accounts

| Account | Email | Password |
| --- | --- | --- |
| Administrator | admin@campus.edu | Admin@123 |
| Alex | alex.chen@campus.edu | Student@123 |
| Priya | priya.patel@campus.edu | Student@123 |
| Marcus | marcus.johnson@campus.edu | Student@123 |

The original one-click buttons sign in to these accounts. A fresh database gets the original sample reports. Registration creates student accounts; the seeded administrator handles reviews. Passwords use bcrypt. Bearer sessions are stored as hashes in SQLite and survive restarts until expiry or logout.

## Features in the existing pages

- **Report Lost / Report Found:** Java validation, automatic matching and Save draft / Restore draft. Drafts save text fields; photos must be attached again.
- **My Reports:** keyword/category/location search, CSV export, activity history and report-specific labels from Java subclasses.
- **Messages:** private text/photo/video chat, keyword-vs-model matching comparison, dismissal/reopening and two-person handover.
- **Complaints:** automatic escalation after dismissal, participant details, administrator conversation review and tracked status.
- **Administrator:** all reports, match suggestions, approvals/rejections and statistics.

Found dates may be later than lost dates. Gaps up to seven days provide date-similarity evidence; identical dates are not required. Automatic matching needs an overall model score of **46/100**. A score suggests a connection, not proof of ownership.

There is no separate Java tab. See [JAVA_FEATURES.md](JAVA_FEATURES.md) and [the code-snapshot PDF](docs/java-features/Java-Features-Guide.pdf) for the classroom explanation.

## Project layout

```text
src/main/java/edu/thapar/campusfinder/
  CampusFinderServer.java   Java HTTP server and original API routes
  FeatureService.java       Drafts, search, comparison, logging, handover
  EvaluateModel.java        Java evaluation of the fitted model
  model/                    Encapsulation, inheritance, report objects
  service/                  Authentication, matching, application rules
  repository/               Prepared statements and transactions
  exception/                Custom application exception
src/main/resources/
  static/                   Original website and images
  model.json                Fitted scaler, coefficients, dictionaries
  schema.sql                SQLite schema
  demo-items.json           Original demonstration reports
src/test/                   Java unit, parity and HTTP tests
research/                   Historical synthetic data/evaluation records
docs/                       Feature explanations and code snapshots
```

## Test and evaluate

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
java -cp target/campusfinder.jar edu.thapar.campusfinder.EvaluateModel
```

Tests start the real Java server with temporary databases. They cover authentication, legacy bcrypt compatibility, matching with a seven-day date gap, privacy, drafts, search, CSV, uploads, messaging, complaints, admin permissions, handover, rollback and restart persistence.

The extractor and inference are also checked against **100 reference pairs**, including all 50 feature values and rounded predictions from the original model.

The bundled classifier preserves the fitted StandardScaler and Logistic Regression parameters. EvaluateModel runs Java inference on the original synthetic test partition. This reproduces the existing model; it is not a new training run or real-campus benchmark. Historical data and the fitted model are included; a new model-training pipeline is not included in this web conversion.

## Local data and migration

Databases, uploads, drafts and logs live in `data/` and are excluded from Git. The JAR contains no user data.

To reuse a previous database, stop the previous server and place `campus_lost_found.db` in the Java data directory. Copy `uploads/` alongside it and `java-data/drafts/` if needed. Java adds tables/missing legacy columns without replacing users or reports. Imported bcrypt passwords remain usable; sign in again to obtain a Java session instead of the old Python JWT.

Based on [Simar32700/ML--Lost-and-Found](https://github.com/Simar32700/ML--Lost-and-Found), baseline `d928b8d3617aa4df45fa4790f324c62588804752`. The current code replaces its Python backend with Java.
