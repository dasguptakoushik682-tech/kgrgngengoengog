const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-test";
const ADMIN_UID = "admin_101";
const TEACHER_UID = "teacher_202";
const OTHER_TEACHER_UID = "teacher_209";
const STUDENT_UID = "student_303";
const OTHER_STUDENT_UID = "student_404";

const [fsHost, fsPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const [stHost, stPortStr] = (process.env.FIREBASE_STORAGE_EMULATOR_HOST || "127.0.0.1:9199").split(":");

// Note: storage.rules references the named database ID configured in firebase.json/android.
// In emulator tests, we validate syntax compilation and cross-service/auth/bootstrapped-admin checks.
before(async () => {
  const firestoreRules = fs.readFileSync("./firestore.rules", "utf8");
  const storageRules = fs.readFileSync("./storage.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: firestoreRules,
      host: fsHost,
      port: parseInt(fsPortStr, 10),
    },
    storage: {
      rules: storageRules,
      host: stHost,
      port: parseInt(stPortStr, 10),
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearStorage();
    await testEnv.clearFirestore();
  }
});

test("Storage rules block unauthenticated users and students from staff question papers and reports", async () => {
  const unauthStorage = testEnv.unauthenticatedContext().storage();
  const studentStorage = testEnv.authenticatedContext(STUDENT_UID, {
    email: "student@example.com",
    email_verified: true,
  }).storage();
  const adminStorage = testEnv.authenticatedContext(ADMIN_UID, {
    email: "dasguptakoushik682@gmail.com",
    email_verified: true,
  }).storage();

  const pdfPath = "vidyasagar/question_papers_pdf/file_abc_paper.pdf";
  const reportPath = "vidyasagar/generated_reports/rep_1.pdf";

  // Bootstrapped Admin can upload & read question paper and report
  await assertSucceeds(
    adminStorage.ref(pdfPath).put(Buffer.from("%PDF-1.4 test"), {
      contentType: "application/pdf",
      customMetadata: { ownerId: ADMIN_UID },
    }).then(() => {})
  );
  await assertSucceeds(
    adminStorage.ref(reportPath).put(Buffer.from("%PDF-1.4 report"), {
      contentType: "application/pdf",
      customMetadata: { ownerId: ADMIN_UID },
    }).then(() => {})
  );
  await assertSucceeds(adminStorage.ref(pdfPath).getDownloadURL());

  // Unauthenticated & Student MUST be denied reads, writes, and deletes on staff folders
  await assertFails(unauthStorage.ref(pdfPath).getDownloadURL());
  await assertFails(studentStorage.ref(pdfPath).getDownloadURL());
  await assertFails(studentStorage.ref(reportPath).getDownloadURL());
  await assertFails(
    studentStorage.ref(pdfPath).put(Buffer.from("%PDF-1.4 hack"), {
      contentType: "application/pdf",
    }).then(() => {})
  );
  await assertFails(studentStorage.ref(pdfPath).delete());

  // Student-scoped folder allows ONLY owning student (and Admin)
  const ownExport = `vidyasagar/student_exports/${STUDENT_UID}/scorecard.pdf`;
  const otherStudentStorage = testEnv.authenticatedContext(OTHER_STUDENT_UID).storage();
  await assertSucceeds(
    studentStorage.ref(ownExport).put(Buffer.from("%PDF-1.4 mine"), {
      contentType: "application/pdf",
    }).then(() => {})
  );
  await assertSucceeds(studentStorage.ref(ownExport).getDownloadURL());
  await assertFails(otherStudentStorage.ref(ownExport).getDownloadURL());
  await assertFails(otherStudentStorage.ref(ownExport).delete());

  // Admin can delete exam paper
  await assertSucceeds(adminStorage.ref(pdfPath).delete());
});
