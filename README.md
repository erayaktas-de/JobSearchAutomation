# Werkstudent Job Bot

A small Java bot that looks for new **Werkstudent (working student) IT jobs** around **Darmstadt and Frankfurt** and sends them to **Telegram**, with buttons to prepare an application. It runs on GitHub Actions (free), so no computer or server has to stay on.

## How it works

1. Fetches current postings from these sources:
   - [Bundesagentur für Arbeit Jobsuche](https://www.arbeitsagentur.de/jobsuche/) (public job search API)
   - [Arbeitnow](https://www.arbeitnow.com) (free public job board API)
2. Keeps only postings that
   - were first published in the last 15 days,
   - have "Werkstudent" / "Working Student" in the title,
   - match an IT topic in the title or in the occupation (e.g. software, data, cyber, informatik),
   - do not contain excluded words (e.g. senior, lead).
3. Remembers what it has already sent (in a `seen.txt` list) and only sends **new** postings.
4. Sends one Telegram message per new posting (title, company, location, link) with two buttons: **✍️ Bewerben** and **⏭ Überspringen**. With an applicant profile, every posting also gets a **match score**, e.g. `⭐ 7/10 · passt: Java, Git · fehlt: Docker`, and the best matches come first (see "Match score" below).
5. **✍️ Bewerben** (needs an applicant profile, see below): the bot sends a ready-to-paste **cover letter prompt** (your profile + the full posting text + instructions) and the contact e-mail if the posting has one. Paste it into [Claude](https://claude.ai) and you get a German Anschreiben for this posting. No API key needed.
6. Send Claude's letter back to the bot **as a reply** to the prompt message (long-press the message → Reply). The bot answers with the letter as a **PDF** in German business letter layout, ready to attach. You review it and apply yourself.

The workflow runs every hour: it handles the buttons and replies of the last hour each time, and searches for new postings once a day (from 09:00 German time). Telegram keeps button presses and messages for 24 hours, so nothing gets lost between two runs. Buttons and replies therefore take up to an hour to be answered; start **Run workflow** in the Actions tab if you do not want to wait.

Built with Java 21 and Maven; libraries: [Jackson](https://github.com/FasterXML/jackson) (JSON) and [OpenPDF](https://github.com/LibrePDF/OpenPDF) (PDF).

## Setup

### 1. Create a Telegram bot

1. In Telegram, talk to [@BotFather](https://t.me/BotFather), send `/newbot` and follow the steps. You get a **bot token**.
2. Send any message to your new bot.
3. Open `https://api.telegram.org/bot<TOKEN>/getUpdates` in a browser and copy the number after `"chat":{"id":`. That is your **chat ID**.

### 2. Run it on GitHub Actions

1. Copy this repository to your own account. If you fork it, keep **"Copy the master branch only"** checked (so you do not get someone else's `seen-data` branch), and enable workflows in the **Actions** tab, because GitHub disables scheduled workflows in forks by default.
2. Go to **Settings → Secrets and variables → Actions** and add two repository secrets:
   - `TELEGRAM_TOKEN`
   - `TELEGRAM_CHAT_ID`
3. Open the **Actions** tab, choose **Job Bot** and click **Run workflow** once to test it.

The workflow in `.github/workflows/job-bot.yml` then runs every hour. GitHub may start scheduled runs a bit late. After each run the bot saves its state (already-sent postings, open applications, last Telegram update) to a separate `seen-data` branch (created automatically on the first run), so every user has their own state and the `master` branch stays clean. In a public repository GitHub Actions is free; in a private one the hourly runs use about 750 of the 2,000 free minutes per month.

### Cover letter prompts (optional)

Fill in [`profile.example.md`](profile.example.md) with your own data (studies, skills, experience, availability) and paste the text into the secret `APPLICANT_PROFILE`. Without it the bot works as before and only sends the postings.

When you press **✍️ Bewerben** under a posting, you get the prompt for it. Copy the prompt into Claude; the instructions tell it to use only facts from your profile. Long prompts come in numbered parts (Telegram allows about 4000 characters per message).

### Cover letter as PDF

Reply to the prompt message in Telegram with Claude's letter (from the greeting to the signature) and the bot sends back the PDF. You can also do it on your computer: save the letter as `letter.txt` and run

```
mvnw package
java -cp target/job-bot.jar de.erayaktas.jobbot.CoverLetterPdf letter.txt "ACME GmbH" "Darmstadt" "Werkstudent IT" Anschreiben.pdf
```

The letter head comes from your profile. Add these lines to `profile.md` (or the `APPLICANT_PROFILE` secret) if they are not there yet: `Name:`, `Adresse:` (e.g. `Musterstraße 1, 64283 Darmstadt`), `E-Mail:`, `Telefon:`. Without `Adresse:` the place in the date line is taken from `Wohnort:`. The PDF uses the standard font Helvetica: German umlauts and ß work, Turkish letters such as ş or ğ do not.

### Match score

Without any AI, the bot looks for known skills (Java, Python, SQL, Docker, Cloud, ...) in the posting text and checks which of them also appear in your profile: `score = 2 + 8 × (skills you have ÷ skills the posting names)`, from 2 to 10. A posting that names none of the known skills gets a neutral 5. The skill list is `SKILLS` in `MatchScore.java`; add your own skills to your profile so they count.

To hide weak matches, add a repository **variable** (Settings → Secrets and variables → Actions → Variables) `MIN_SCORE`, e.g. `4`. Hidden postings are still remembered, so they do not come back.

### Troubleshooting

- **"0 new postings sent" although postings are listed:** the bot thinks it already sent them. Delete the `seen-data` branch in your repository (and any old `seen.txt` file) and run the workflow again.
- **No Telegram message at all:** check that both secrets are set and that you sent a message to your bot first (Telegram bots cannot write to you before that).
- **Buttons or replies are not answered:** wait for the next hourly run or start **Run workflow**. Do not run the bot on your computer with the same token at the same time: whichever run fetches the Telegram updates first handles them.

### 3. Run it locally (optional)

The project is built with [Maven](https://maven.apache.org). You do not need to install Maven: the Maven Wrapper (`mvnw` / `mvnw.cmd`) downloads the right version on first use. Only Java 21 is needed.

Build the bot (this also runs the tests) and start it:

```
set TELEGRAM_TOKEN=your-token
set TELEGRAM_CHAT_ID=your-chat-id
mvnw package
java -jar target/job-bot.jar
```

(On Linux or macOS use `export` instead of `set` and `./mvnw` instead of `mvnw`.) Useful commands:

| Command | What it does |
|---|---|
| `mvnw compile` | Compiles the code into `target/classes` |
| `mvnw test` | Compiles and runs the tests in `src/test/java` |
| `mvnw package` | Compiles, tests and builds `target/job-bot.jar` |
| `mvnw clean` | Deletes the `target` folder |

Locally the profile is read from `profile.md` (copy `profile.example.md`), the list of sent postings is stored in `seen.txt` and the rest of the state in the `state` folder. All of them are ignored by Git. A local run always searches for jobs; set `SEARCH_JOBS=daily` to search only once a day.

## Adapt it to your own search

The bot is set up for IT working-student jobs around Darmstadt and Frankfurt. To use it for yourself:

1. **Your data:** nothing personal is in the code. Write your own profile from [`profile.example.md`](profile.example.md) and put it into your own `APPLICANT_PROFILE` secret (or a local `profile.md`). Use your own `TELEGRAM_TOKEN` and `TELEGRAM_CHAT_ID`.
2. **Your city:** change `cities` in `main` (searched at the Bundesagentur, e.g. `"München"`) and `ARBEITNOW_LOCATIONS` to the same places in lowercase (e.g. `"münchen"`, `"munich"`). Adjust `BA_RADIUS_KM` if you want a wider area.
3. **Your field:** replace the words in `TOPICS` with your field, e.g. `"marketing"`, `"controlling"`, `"finance"` for business jobs. Remove those words from `EXCLUDED` if they are listed there.
4. **Another kind of job:** for internships instead of working-student jobs, change `REQUIRED` (e.g. `"praktikum"`, `"internship"`) and `BA_QUERIES` (e.g. `"Praktikum"`).
5. **Your cover letter style:** edit `INSTRUCTIONS` in the `CoverLetterPrompt` class, e.g. to get the letter in English or to change its length.

After a change, push it and start **Run workflow** once in the Actions tab to check the log.

## Configuration

Everything is at the top of `src/main/java/de/erayaktas/jobbot/JobBot.java`:

| Setting | What it does |
|---|---|
| `REQUIRED` | Words the title must contain (werkstudent, working student) |
| `TOPICS` | IT topics to match in title or occupation |
| `EXCLUDED` | Words that remove a posting (senior, lead, ...) |
| `MAX_AGE_DAYS` | Only postings published in the last N days |
| `cities` (in `main`) | Cities searched at the Bundesagentur |
| `BA_QUERIES` | Search words at the Bundesagentur (Werkstudent, Working Student) |
| `BA_RADIUS_KM` | Search radius around each city in km |
| `ARBEITNOW_LOCATIONS` | Location words accepted from Arbeitnow |
| `SKILLS` (in `MatchScore.java`) | Skills used for the match score |
| `SEARCH_FROM_HOUR` | With `SEARCH_JOBS=daily`: search once a day from this hour (German time) |

The instructions for the cover letter (length, tone, rules) are in `INSTRUCTIONS` in the `CoverLetterPrompt` class at the end of the same file.

After a change, run `mvnw test` to check that the filter still works as expected (the tests are in `src/test/java/de/erayaktas/jobbot/`).

## Notes

- Tokens are never stored in the code. They are read from environment variables or GitHub Secrets.
- Your profile stays private too: in GitHub it is a secret, locally `profile.md` is not committed. It only goes into the prompts the bot sends to your own Telegram chat.
- The Bundesagentur API is a public endpoint without official documentation. It changed once already (v4 to v6), so it may need an update again some day. The bot searches all offer types, because most Werkstudent ads there are listed as "Praktikum/Trainee", not as "Arbeit", and it reads every result page.
- Arbeitnow provides its API for free and asks users not to abuse it and to link back to the site. This bot makes only a few requests per day, and every Arbeitnow posting links to [arbeitnow.com](https://www.arbeitnow.com).
- Built for personal use. Please respect the terms of the sources you use.
