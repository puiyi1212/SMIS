<p align="center">
  <img src="src/main/resources/static/images/smis-graduation-logo.png" alt="SMIS logo" width="120">
</p>

# Student Mock Interview System (SMIS)

SMIS is a web application for students to practise speaking and prepare for interviews. It uses Spring Boot, Java 17, and text-file storage.

- **Speech Studio** lets students record or upload audio, play it back, and get an AI transcript, score, and feedback.
- **Interview Game** generates five practice questions based on the selected category and difficulty.
- **Dashboard and My History** show practice scores and recent activity.

## Installation Guide

### Step 1. Install Java and Maven

1. Install the Java 17 JDK for your operating system. [Download Eclipse Temurin JDK 17](https://adoptium.net/temurin/releases/?version=17)
2. Install Apache Maven and add its `bin` directory to your PATH. [Maven installation guide](https://maven.apache.org/install.html)
3. Open a new terminal and check that both commands display a version number.

   ```bash
   java -version
   mvn -version
   ```

### Step 2. Configure AI

Copy `.env.example` to `.env` if you are setting up SMIS for the first time. Add an `ILMU_API_KEY` or `OPENAI_API_KEY` for transcription, question generation, and coaching feedback. Restart SMIS after changing the key. [ILMU Console](https://console.ilmu.ai/)

### Step 3. Run SMIS

From the folder containing `pom.xml`, run

```bash
mvn spring-boot:run
```

Open the login page at [localhost:8080](http://localhost:8080/).

### Saved data

SMIS saves student accounts, profiles, speech practices, and interview drafts and results to `data/smis.txt`. The first UTF-8 line records the file format version, record counts, and next IDs. Each following line holds one JSON record. The app reloads these records into typed arrays on startup. Profile images and speech recordings are encoded as Base64 text, and passwords are stored as salted hashes.

Keep the data file private and use the same path on every restart. To choose a different location, set `SMIS_DATA_FILE`. Only one running SMIS instance can open a given data file at a time.

### Import an existing MySQL database

Stop the old SMIS app and leave its MySQL database running. Keep the existing `DB_HOST`, `DB_PORT`, `DB_DATABASE`, `DB_USERNAME`, and `DB_PASSWORD` in `.env`. On the first run, before the target text file exists, run

```bash
SMIS_IMPORT_MYSQL=true mvn spring-boot:run
```

The import reads the existing MySQL records and creates the text file. Later starts use that file. If a text file already exists, the import keeps it intact.

## GitHub Repository

Use the **Code** menu on the SMIS repository to clone it or choose **Download ZIP**. After extracting the ZIP, open the folder containing `pom.xml` and follow the installation guide.

## Student Accounts

### Create a demo student account

A fresh text file starts with an empty student list. On the login page, select **Register** and enter your own details or use sample details for local testing.

| Field | Example |
| --- | --- |
| Student ID | `demo001` |
| Full name | Demo Student |
| Email | `student@example.com` |
| Password | Choose a password with at least six characters |

After registration, log in using the same **Student ID** and password. SMIS stores passwords as salted hashes.

## Using SMIS

1. In **Speech Studio**, select **Speech**, **Presentation**, or **Interview**. Record with your microphone or upload an audio file up to 20 MB. Select **Analyse recording** for the transcript, score, and feedback.
2. In **Interview Game**, select a category and difficulty to load the questions. Select **Start interview** to hear the AI interviewer. Turn on the **Microphone** to answer, then turn it off to receive feedback or a follow-up. After all five answers are transcribed, select **Analyse interview** in the last round. You can use **End interview** to stop and resume from the saved draft, including after a restart. The **Camera** icon controls video independently. Where browser speech recognition is supported, transcript text appears as you speak. Stop recording to get the final transcript. The review shows response playback, a score breakdown by skill, and coaching feedback. Camera recording is available on localhost or HTTPS. Videos stay in the current tab, while submitted text and scores can be reopened from My History.
3. Open **My History** to see saved practice entries, or use the dashboard to track scores and recent activity.

## Frontend Development

While Spring Boot is running, save changes under `src/main/resources/static` and refresh the browser. Restart Spring Boot after changing Java source, `pom.xml`, or `.env`.
