<p align="center">
  <img src="src/main/resources/static/images/smis-graduation-logo.png" alt="SMIS logo" width="120">
</p>

# Student Mock Interview System (SMIS)

SMIS is a web application for students to practise speaking and prepare for interviews. It uses Spring Boot, Java 17, and MySQL.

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

### Step 2. Start MySQL

1. Install and start Docker with Docker Compose. [Docker Compose installation guide](https://docs.docker.com/compose/install/)
2. Open the `InterviewTraining` folder that contains `pom.xml` and `compose.yaml`.
3. Copy `.env.example` to `.env` if you are setting up SMIS for the first time.

   In Bash or WSL, run

   ```bash
   cp .env.example .env
   ```

   In PowerShell, run

   ```powershell
   Copy-Item .env.example .env
   ```

4. In `.env`, set `DB_PASSWORD` for the SMIS database user and a different `SMIS_MYSQL_ROOT_PASSWORD` for the MySQL root account. Keep this file private.
5. Start MySQL and wait for it to finish initialising.

   ```bash
   docker compose up -d
   docker compose logs mysql
   ```

#### Optional MySQL Workbench connection

To browse the database, create a **Standard (TCP/IP)** connection using the defaults below. [Download MySQL Workbench](https://dev.mysql.com/downloads/workbench/)

| Setting | Value |
| --- | --- |
| Hostname | `127.0.0.1` |
| Port | `3307` |
| Username | `smis_user` |
| Password | The value of `DB_PASSWORD` in your local `.env` |
| Default schema | `db_smis` |

### Step 3. Configure AI

Create an API key and paste it after `ILMU_API_KEY=` in your local `.env`. Speech Studio uses this key for transcription and AI review. Interview Game uses it to generate practice questions and review submitted answers. [ILMU Console](https://console.ilmu.ai/)

If you already use OpenAI, you can set `OPENAI_API_KEY` instead and leave `ILMU_API_KEY` blank. Restart Spring Boot whenever you change the key.

### Step 4. Run SMIS

1. In the `InterviewTraining` folder, run

   ```bash
   mvn spring-boot:run
   ```

2. Spring Boot creates the `students`, `speech_practices`, and `interview_sessions` tables on startup.
3. Open the login page in your browser. [Open SMIS on localhost](http://localhost:8080/)

## GitHub Repository

Use the **Code** menu on the SMIS repository to clone it or choose **Download ZIP**. After extracting the ZIP, open the folder containing `pom.xml` and follow the installation guide.

## Student Accounts

### Create a demo student account

A fresh database starts with an empty student list. On the login page, select **Register** and enter your own details or use sample details for local testing.

| Field | Example |
| --- | --- |
| Student ID | `demo001` |
| Full name | Demo Student |
| Email | `student@example.com` |
| Password | Choose a password with at least six characters |

After registration, log in using the same **Student ID** and password. SMIS stores passwords as salted hashes.

## Using SMIS

1. In **Speech Studio**, select **Speech**, **Presentation**, or **Interview**. Record with your microphone or upload an audio file up to 20 MB. Select **Analyse recording** for the transcript, score, and feedback.
2. In **Interview Game**, select a category and difficulty to load the questions. Select **Start interview** to hear the AI interviewer. Turn on the **Microphone** to answer, then turn it off to receive feedback or a follow-up. After all five answers are transcribed, select **Analyse interview** in the last round. You can use **End interview** to stop and resume from the saved draft. The **Camera** icon controls video independently. Where browser speech recognition is supported, transcript text appears as you speak. Stop recording to get the final transcript. The review shows response playback, a score breakdown by skill, and coaching feedback. Camera recording is available on localhost or HTTPS. Videos stay in the current tab, while submitted text and scores can be reopened from My History.
3. Open **My History** to see saved practice entries, or use the dashboard to track scores and recent activity.

## Frontend Development

While Spring Boot is running, save changes under `src/main/resources/static` and refresh the browser. Restart Spring Boot after changing Java source, `pom.xml`, or `.env`.
