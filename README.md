# FinTrack - Count every penny (AKA Xpent)
[![F-Droid](https://img.shields.io/f-droid/v/com.openapps.fintrack?logo=fdroid&logoColor=white)](https://f-droid.org/packages/com.openapps.fintrack/)

FinTrack is a robust, privacy-focused Android expense tracker designed to help you manage your finances with ease. It features automated transaction detection, biometric security, and a flexible budget management system.

## Why FinTrack
- **Automated SMS detection:** Automatically parse transaction messages to save you time.
- **Custom SMS processing rules:** Automate transaction recording by setting up custom SMS parsing rules.
- **Web App :** Record transactions on any device and export data on any device. Creates a local server to record transaction on any devices connected in your local network.
- **Sync to your own cloud:** Auto sync your database to any WebDAV supported cloud provider with optional E2EE support.
- **Encryption at rest:** Once turn on Ultra Secure Mode, your App data remains encrypted on your device as soon as you close the app (not just when you backup database).
- **Financial insights:** App detects anamolies and notifies user for any unusual spending habits, debt crisis, lesser investments, excess liquidity.
- **Loan management:** Manage loans taken or given with auto recording of entries and alerts during repayment every month.

- **Credit cards:** Handy if you are having more than 1 credit card. Just set up billing cycle and payment due dates, app will construct full credit card dashboard for your review.
- **Credit cards usage suggestion:** When you have more than one credit cards, app will suggest best card to use for optimum usage of credit period. 
- **Notes:** Comes with built in notes app for easy note taking within app with drawing, checklist and text notes.
- **Subscription management:** Manage recurring expenses easily.
- **Fetch and use exchange rates:** Multi currency support. Set one currency as your home currency and record any entry in other currencies. App will take care of exchange rate conversions.
- **Negotiation tracker:** Lets user fill in original amount and negotiated amount. Track savings through negotiation for a transaction.
- **CSV / Excel Import:** Import bank statements using CSV files in any format, app lets to assign input fields for each of csv columns letting user decide what to import. (Use Amount if csv columns are negative and positive values to indicate deposit and withdrawals and use combination of Amount and DR_CR if deposit and withdrawals are in one single column with an additional single column to indicate deposit and withdrawal). Apps also takes care of de-duplication so that any transaction already recorded will not be repeated again.
- **Invoice age tracking:** For On Account (Loan), record invoice numbers and track aging of those invoices.
- **FD Maturities Tracker:** Set up FD maturities and track all FDs in one view.
- **Financials Goals:** Mark an account balance or transaction as towards a specific financial goals and track its fund using dedicated goals dashboard. Set up auto allocation rules.
- **Attach images or Files:** Attach files or images when creating a transaction. Please note that files attached will be saved un-encrypted (even if E2EE or ultra secure mode is turned on) and database backup will not include file attachments and user has to manually keep the backup of file attachments.
- **Smart Auto fill:** Type the amount first and app will auto fill account and category if that amount typed is a repetitive transaction (also works if you type merchant name first).
- **Financial Calculators:** Compute / Estimate monthly EMI for a loan, Total corpus amount for an SIP / Step-up SIP you have, Net Present Value, Future Value, IRR or XIRR.
- **Transaction sharing (Raw Strings):** Share a transaction present in your app's database with others externally by copying raw string of the transaction and another user can directly import the raw string into his database without the hassle of recording each transaction parameters again.
- **Multiple DB profile:** App allows user to load multiple DBs at a time allowing convenient switch between multiple DBs at a time.
- **Vehicle Expense Dashboard:** Record expenses relating to vehicle and track them in one place.
- **Smart Category and Account Selector:** Type amount or merchant name first in add transaction view which will automatically select the account and category based on transaction history from the Database.
- **Travel Planner (Beta):** Set up a travel plan with inputs like - travel start date, travel points, source, destination, participants etc and compute the amt owed by who and how much once travel completes. 
- **AI Assistant (on-device, offline - Beta):** Ask questions like "how much did I spend on fuel in the last 3 months?" or "what's my net worth?" in plain language. A local language model (llama.cpp, Qwen3) picks the right query, the app computes the figures from your encrypted database, and the model phrases the answer. Nothing leaves your phone.
- **Salary comparison and Tax Calculator for Indian users** - Compare your old vs new salaries to analyze the difference.

## 🤖 On-device AI Assistant

Drawer → **AI Assistant**. Answers questions about the user's own data, entirely offline.

**How it answers a question**
1. A local model (default: Qwen3 4B Q4_K_M, Apache-2.0; Qwen3 1.7B for 4 GB phones) reads the question and replies with a *tool call* such as `{"tool":"totals","args":{"period":"last_month","category":"Fuel"}}`. Its output is constrained by a GBNF grammar built from the user's real category, account, tag and party names, so it can only produce valid calls.
2. The app runs that tool as parameterised, read-only SQL over the SQLCipher database (same rules as the app's own balance queries: deleted and VOID lines excluded, base-currency amounts, transfers kept separate). All arithmetic (sums, averages, shares, differences, date ranges) is done here, not by the model.
3. The model writes a short answer from those pre-computed facts. Every figure is also shown in a table under the reply, and any number in the answer that does not appear in the data is flagged.

Tools: `totals`, `breakdown` (by category / merchant / account / tag / party / month / weekday), `transactions`, `compare`, `balances` (accounts, groups, net worth), `budgets`, `loans`, `credit_cards`, `dues`, `recurring`, `financial_health`, `goals`, `fixed_deposits`, `invoices`, `travel`, `vehicles`, `notes`.

**Financial health check** (`financial_health`): computed entirely in code over the last 6 complete months — savings rate and trend, emergency fund in months of expenses (accounts marked as emergency fund, otherwise liquid asset accounts), loan repayments as a share of income, credit-card utilisation, budget adherence, subscription load, net-worth change, top spending categories and month-on-month spikes — each rated GOOD / WATCH / CONCERN against common rules of thumb, plus an overall score. The model explains the result and suggests one practical step per concern. Optional **Deep analysis** (chat menu) lets the model reason before answering these questions; slower.

**Notes, travel, vehicles and more**: `notes` searches notes by keyword and, if the optional 84 MB notes-search model (nomic-embed-text v1.5, Apache-2.0, SHA-256 verified) is installed, by meaning; it also lists open to-dos from checklist notes, `[ ]` lines in text notes and upcoming trip checklists. `travel` covers dates, route, checklist and who paid; `vehicles` covers registration expiry and maintenance due/overdue by date or odometer, maintenance and fuel spending. Note vectors are kept in memory only and wiped on lock; nothing derived from your data is written to disk.

**Learning over time (no training)**
- *Memory*: say "remember that my salary comes on the 1st" or "forget what I said about Ravi". The assistant proposes the change and nothing is saved or removed until you confirm. Confirmed facts are included with every question. Manage them under ⋮ → Memory.
- *Phrasing*: tap 👍 under a good answer to save the question and the lookup that answered it; similar questions are then handled the same way. 👎 removes it.
- Both live in two tables (`ai_memory_facts`, `ai_examples`) inside the SQLCipher database, per profile, created on first use. They are deliberately not Room entities, so the schema version and Room identity hash are unchanged (fintrack-linux and existing backups are unaffected). The assistant's only write path is restricted to these two tables.

The notes-search model is installed automatically together with the chat model (separate download queue, same Wi-Fi/mobile-data choice, SHA-256 verified).

Every chat message is selectable and has a copy button; copied text is marked sensitive so Android 13+ hides it from clipboard previews.

**Privacy and isolation**
- The model runs in a separate sandboxed process (`:llm`, `android:isolatedProcess="true"`): its own throw-away UID, no permissions, no network, and no access to the app's files, SQLCipher database, keystore keys or preferences. The app passes it a read-only descriptor of the model file and the prompt text; only text comes back. A malicious `.gguf` that exploited a parser bug would be confined to that empty sandbox. The native library is never loaded into the app's main process.
- If the model process runs out of memory or crashes, the app keeps running; the next question starts a fresh one.
- The model file is downloaded once from Hugging Face (SHA-256 verified) or imported from a local `.gguf`; no financial data is ever sent anywhere.
- The conversation is kept in memory only. It is wiped, and the model process ended (freeing its KV cache), when the app locks, on the 30-second background lock, in Ultra Secure Mode on leaving the app, and on Emergency Purge. The assistant is stopped *before* the database is encrypted or the keys are locked, and it refuses to open a database that is locked at rest, so a question in flight can never reopen it.
- Text from the user or the database is tokenised without special-token parsing, so a merchant named `<|im_end|>` cannot inject instructions.

**Building**
llama.cpp is compiled from source (no prebuilt binaries, nothing downloaded during the build):

```sh
./scripts/fetch-llama.sh          # or: git submodule update --init --recursive
./gradlew assembleRelease
```

Requires NDK 29.0.13113456 and CMake 3.31.6 (SDK Manager). arm64-v8a and x86_64 get the assistant; 32-bit ABIs get a placeholder library and show "not available". ggml builds one CPU kernel variant per ARM feature level and picks the best at runtime.

Unit tests for the tool layer (`app/src/test/.../ai`) run on the JVM against an in-memory SQLite copy of the schema: `./gradlew testDebugUnitTest`.

## 🔒 Security & Encryption Architecture

FinTrack uses a zero-trust, hardware-backed encryption model built on **SQLCipher (AES-256)**, **Android Keystore**, and **PBKDF2WithHmacSHA256**. The app supports three distinct security scenarios depending on your configuration:

### 1. Scenario 1: Default Mode (Device-Key Encrypted)
* **Configuration**: Ultra Secure Mode = **OFF**, Encrypt Backups = **OFF**.
* **How it works**: The live database on disk is encrypted via SQLCipher using a random 256-bit **Device Key**. This key is protected and wrapped using the non-exportable hardware-backed **Android Keystore** (`fintrack_db_wrap_v1`).
* **User Experience**: The database opens automatically when launching the app without requiring a password.
* **Security Property**: Protected against off-device data extraction or file theft; access on-device requires device lock screen PIN/Biometrics.

### 2. Scenario 2: Keystore-Bound Dual-Factor Key Encapsulation Mode
* **Configuration**: Ultra Secure Mode = **OFF**, Encrypt Backups / WebDAV Sync = **ON** (Master Password set).
* **How it works**:
  * The database key is encrypted with a password-derived key and the resulting payload is wrapped inside the **Android Keystore**.
  * On app launch, the key is unwrapped via Keystore + stored derived key, opening the live database **without prompting the user to type the Master Password every time**.
* **Emergency Key Purge**: Users can instantly purge session keys from RAM at any time without opening the app via:
  * **Quick Settings Tile**: Pull down the notification shade and tap **Purge Keys**.
  * **Launcher Shortcut**: Long-press the FinTrack app icon and select **Purge Keys**.
* **Data Recovery**: Typing the Master Password on the app unlock screen re-derives the key, and restores database.

### 3. Scenario 3: Ultra Secure Mode (Password-Bound Maximum Protection)
* **Configuration**: Ultra Secure Mode = **ON**.
* **How it works**:
  * The live database key is derived dynamically
  * Whenever the app locks or closes, encryption key is completely wiped from RAM. No plaintext database or encryption key exists anywhere on disk or in memory at rest. Any user with only phone's PIN or biometric access cannot decrypt the database without the master password. 
* **User Experience**: Re-opening the app requires entering the Master Password (or Biometric unlock) every time.
* **Security Property**: Maximum protection. The database at rest cannot be decrypted without knowledge of the Master Password, even if the device is rooted or physically extracted.

### 📦 Backup File & WebDAV Sync Encryption (`.xpt` Archives)
* External backup files and WebDAV cloud sync payloads are encrypted using **AES-256-GCM** with **PBKDF2WithHmacSHA256** key derivation (**600,000 iterations** and a fresh **32-byte random salt** for every file).
* Reasonably protected against brute-force and rainbow-table attacks (Ensure to keep master password as long as possible, preferably 14+ characters with combination of upper case, lower case, numbers and special characters).

## Other Features
- **Multi Category:** In same Add transaction screen, pick more than one expense/ income categories to save your time by avoiding creation of multiple entries for the same shopping transaction.
- **Multi Account:** Assume you bought a phone with 50% by paying cash and 50% by making online payment, app lets to record this entry using one single add transaction interface. You can record a transaction involving multiple accounts in just one entry. 
- **Biometric Security:** Secure your financial data with Fingerprint, Face ID, or System PIN.
- **Budgeting System:** Set targets for any category (Daily, Weekly, Monthly, Yearly) and track your progress in real-time.
- **Advanced Tags:** Organize transactions with multi-select tags for deep analytical insights.
- **Integrated Calculator:** Perform quick calculations directly within the amount field.
- **Global Search:** Search through all transaction notes, accounts, categories, and tags instantly.
- **Dual Number Systems:** Toggle between **Lakhs/Crores** (Indian) and **Millions/Billions** (International) formatting.
- **Database Management:** 
    - Full manual and scheduled backups.
    - Export transactions to CSV/Excel.
    - Seamlessly import existing database files.

[<img src="https://f-droid.org/badge/get-it-on.png"
    alt="Get it on F-Droid"
    height="80">](https://f-droid.org/packages/com.openapps.fintrack)

[<img alt="Get it on GitHub" src="https://raw.githubusercontent.com/Kunzisoft/Github-badge/main/get-it-on-github.png" width="240">](https://github.com/Dozzeyy/FinTrack/releases/latest)
[<img alt="Get it on Google Play" src="http://steverichey.github.io/google-play-badge-svg/img/en_get.svg" width="240">](https://play.google.com/store/apps/details?id=org.vahak.xpent)

[Visit us for more info](https://vahak.org)

To verify the downloaded APK use this SHA256 fingerprint of the signing certificate - `68:EB:C8:89:43:C4:A7:35:29:E7:D0:1E:C8:02:F9:FF:3A:96:5B:05:3C:8A:40:70:23:7B:6D:A7:A4:ED:F5:90`


Check App screenshots here
<div style="display: flex; justify-content: center; gap: 10px; flex-wrap: wrap;">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Screen 1" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Screen 2" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Screen 3" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Screen 4" width="200">
</div>

<div style="display: flex; justify-content: center; gap: 10px; flex-wrap: wrap;">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Screen 1" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" alt="Screen 2" width="200">
    <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" alt="Screen 2" width="200">
    <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" alt="Screen 2" width="200"> 
</div>

<div style="display: flex; justify-content: center; gap: 10px; flex-wrap: wrap;">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/9.png" alt="Screen 1" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/10.png" alt="Screen 2" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/11.png" alt="Screen 3" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" alt="Screen 4" width="200">
</div>

<div style="display: flex; justify-content: center; gap: 10px; flex-wrap: wrap;">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" alt="Screen 1" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/14.png" alt="Screen 2" width="200">
  <img src="https://raw.githubusercontent.com/Dozzeyy/FinTrack/main/fastlane/metadata/android/en-US/images/phoneScreenshots/15.png" alt="Screen 3" width="200">
</div>

## 🛠 Tech Stack

- **Language:** Kotlin
- **UI Framework:** Jetpack Compose
- **Database:** Room (SQLite with TRUNCATE journal mode for data integrity)
- **Background Tasks:** WorkManager (for scheduled backups)
- **Security:** Android Biometric API

## 📂 Project Structure

- `app/src/main/kotlin/com/openapps/fintrack/data`: Data entities, DAO, and database configuration.
- `app/src/main/kotlin/com/openapps/fintrack/ui`: Composable screens and ViewModel logic.
- `app/src/main/kotlin/com/openapps/fintrack/ui/theme`: App-wide theme configuration (Light, Dark, OLED Dark).

## 📄 License

This project is open-source, Licensed under the GNU GPL v3.0 or later; see LICENSE.txt. You are free to contribute. For inquiries, contact: app.upstream242@passmail.com

---
*Built with ❤️ to help you take control of your financial journey.*
