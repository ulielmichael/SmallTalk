<div dir="rtl">

# SmallTalk

אפליקציית ווב להודעות בזמן אמת: צ'אטים פרטיים, קבוצות ושיתוף קבצים.
נבנתה עם Java 17, ‏Spring Boot, ‏MongoDB, ושני ממשקים על אותו שרת: React (בעברית) ו-Vaadin.

## התקנה והרצה

צריך להתקין: JDK 17 ומעלה, Maven, ו-Docker (או שרת MongoDB אחר).

</div>

```bash
git clone https://github.com/ulielmichael/SmallTalk.git
cd SmallTalk
docker compose up -d mongo
mvn spring-boot:run
```

<div dir="rtl">

הממשק החדש בעברית נמצא בכתובת http://localhost:8080/app/, והממשק הקודם (Vaadin) בכתובת http://localhost:8080. אותם משתמשים וצ'אטים מופיעים בשניהם. ההרצה הראשונה מורידה את Node ואת חבילות הממשק, ולכן היא ארוכה יותר.

יוצרים שני משתמשים בכפתור "אין לי עדיין חשבון", ונכנסים עם השני בחלון גלישה בסתר כדי לנסות צ'אט.

אפשר גם להריץ את כל המערכת ב-Docker, בלי Java ו-Maven: `docker compose up -d --build`. בדיקת תקינות: `/actuator/health`.

## הגדרות (משתני סביבה)

| משתנה | ברירת מחדל | תפקיד |
|---|---|---|
| `MONGODB_URI` | `mongodb://localhost:27017/smalltalk` | כתובת מסד הנתונים, למשל של MongoDB Atlas |
| `SMALLTALK_ENCRYPTION_KEY` | ריק | מפתח הצפנה: 32 בתים ב-Base64 (`openssl rand -base64 32`) |
| `SMALLTALK_KEY_FILE` | `~/.smalltalk/master.key` | הקובץ שבו נוצר מפתח אוטומטית, אם לא הוגדר מפתח |
| `PORT` | `8080` | הפורט של השרת |
| `LAUNCH_BROWSER` | `true` | פתיחת דפדפן בהרצה |

- אין לשמור סיסמאות בקובץ `application.properties`.
- חשוב לגבות את מפתח ההצפנה. בלעדיו אי אפשר לקרוא הודעות שמורות. שני מחשבים שמחוברים לאותו מסד נתונים חייבים להשתמש באותו מפתח.

## בדיקות ובנייה

</div>

```bash
mvn test                      # database tests are skipped
TEST_MONGODB_URI=mongodb://localhost:27017 mvn test   # all tests, in temporary databases
mvn -Pproduction package      # creates target/smalltalk-0.0.1-SNAPSHOT.jar
java -jar target/smalltalk-0.0.1-SNAPSHOT.jar
```

<div dir="rtl">

## מבנה הקוד

- `web/` הוא ממשק ה-React. הבנייה שלו נכנסת אוטומטית לתוך השרת.
- `src/main/java/mu/smalltalk/api` הוא ה-API: ‏REST תחת `/api`, ועדכונים חיים ב-WebSocket בכתובת `/api/live`.
- `Services`, ‏`entitis` ו-`Repositories` הם הלוגיקה והנתונים, משותפים לשני הממשקים.
- `Pages` הוא ממשק ה-Vaadin.

העולם התלת-ממדי (Three.js) נמצא ב-`web/src/world.ts`, ונטען אחרי שהדף כבר שמיש. אלמנטים עם `data-slot` קובעים איפה עומדים הכיתוב והדמויות. בדפדפן בלי WebGL מוצגות דמויות שטוחות, ומי שביקש במערכת ההפעלה פחות תנועה מקבל תמונה עומדת.

לפיתוח הממשק, כשהשרת כבר רץ:

</div>

```bash
cd web
npm install
npm run dev
```

<div dir="rtl">

כדי לדלג על בניית הממשק ב-Maven מוסיפים `-Dskip.npm -Dskip.installnodenpm`.

## איים ומזג אוויר

בממשק ה-React כל שיחה היא אי צף. הנוף, העצים והבית נקבעים לפי מזהה השיחה, ולכן לכל שיחה תמיד אותו אי (`web/src/islands.ts`). מזג האוויר מראה מה קורה בה (`weatherOf` ב-`web/src/Messenger.tsx`):

| מזג אוויר | משמעות |
|---|---|
| שמש | יש כאן מישהו עכשיו |
| רוח | מישהו מקליד |
| גשם | הודעות מחכות לך. מחמש הודעות זו סערה |
| קשת | קראת את ההודעות שחיכו |
| לילה | אף אחד לא מחובר |
| שלג | שבוע בלי הודעות |

## אבטחה: מה יש ומה עדיין אין

- תוכן הודעות, קבצים ושמות קבצים נשמרים מוצפנים ב-AES-256-GCM, עם מפתח נפרד לכל צ'אט. סיסמאות נשמרות כ-BCrypt.
- הכניסה בממשק החדש נשמרת בעוגיית HttpOnly, ובמסד הנתונים נשמר רק גיבוב שלה. אפשר לנתק מכשירים מתוך הפרופיל.
- כל קריאה וכל פעולה נבדקות בשרת מול רשימת חברי הצ'אט. קבצים שאינם תמונה או שמע מוגשים להורדה בלבד.
- **זו עדיין אינה הצפנה מקצה לקצה.** ההצפנה מתבצעת בשרת, ולכן מי ששולט בשרת יכול לקרוא הודעות. המחלקות `ECDHService` ו-`DigitalSignatureService` קיימות בקוד אך אינן מחוברות לצ'אט.
- הודעות שנשמרו בגרסה הראשונה מוצגות כרגיל, אך נשארות לא מוצפנות במסד הנתונים.
- בסביבה אמיתית יש להריץ מאחורי שרת HTTPS, עם `COOKIE_SECURE=true` ו-`FORWARD_HEADERS=framework`.

</div>
