const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_101";
const TEACHER_UID = "teacher_202";
const STUDENT_UID = "student_303";
const OTHER_STUDENT_UID = "student_404";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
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
    await testEnv.clearFirestore();
  }
});

async function seedRoles() {
  const now = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("admins").doc(ADMIN_UID).set({
      userId: ADMIN_UID,
      email: "dasguptakoushik682@gmail.com",
      fullName: "Principal Admin",
      createdAt: now,
    });
    await db.collection("teachers").doc(TEACHER_UID).set({
      userId: TEACHER_UID,
      fullName: "Prof. Sen",
      department: "Physics",
      email: "sen@vidyasagar.edu",
      approved: true,
      createdAt: now,
      updatedAt: now,
    });
  });
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("exams").where("status", "in", ["published", "locked"]).get());
  await assertFails(unauth.collection("answer_keys").doc("exam_1").get());
  await assertFails(unauth.collection("users").doc("u1").get());
});

test("Students cannot self-assign admin/teacher roles or read other users", async () => {
  const studentDb = testEnv.authenticatedContext(STUDENT_UID, {
    email: "student@example.com",
    email_verified: true,
  }).firestore();
  const now = new Date(Date.now() - 2000);

  // Self-assigning admin fails
  await assertFails(
    studentDb.collection("users").doc(STUDENT_UID).set({
      userId: STUDENT_UID,
      email: "student@example.com",
      displayName: "Aarav Roy",
      role: "admin",
      preferredLanguage: "en",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Creating student profile succeeds
  await assertSucceeds(
    studentDb.collection("users").doc(STUDENT_UID).set({
      userId: STUDENT_UID,
      email: "student@example.com",
      displayName: "Aarav Roy",
      role: "student",
      preferredLanguage: "en",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Student cannot list all users
  await assertFails(studentDb.collection("users").get());
});

test("Teachers can create exams, questions, and answer keys; students NEVER see answer keys", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 3000);
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();
  const studentDb = testEnv.authenticatedContext(STUDENT_UID).firestore();

  await assertSucceeds(
    teacherDb.collection("exams").doc("exam_1").set({
      titleEn: "Physics Midterm",
      titleBn: "পদার্থবিজ্ঞান মধ্যবর্তী পরীক্ষা",
      subject: "Physics",
      semester: "Semester 2",
      examDate: "2026-11-25",
      durationMinutes: 30,
      passPercentage: 40,
      status: "published",
      teacherId: TEACHER_UID,
      teacherName: "Prof. Sen",
      questionCount: 1,
      totalMarks: 5,
      allowEnglish: true,
      allowBengali: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    teacherDb.collection("exams").doc("exam_1").collection("questions").doc("q1").set({
      examId: "exam_1",
      teacherId: TEACHER_UID,
      published: true,
      orderIndex: 0,
      questionEn: "What is the SI unit of force?",
      questionBn: "বলের এসআই একক কী?",
      marks: 5,
      options: [
        { key: "A", textEn: "Newton", textBn: "নিউটন" },
        { key: "B", textEn: "Joule", textBn: "জুল" },
        { key: "C", textEn: "Watt", textBn: "ওয়াট" },
        { key: "D", textEn: "Pascal", textBn: "প্যাসকেল" },
      ],
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    teacherDb.collection("answer_keys").doc("exam_1").set({
      examId: "exam_1",
      teacherId: TEACHER_UID,
      answers: { q1: "A" },
      createdAt: now,
      updatedAt: now,
    })
  );

  // Student can read published exam & questions
  await assertSucceeds(
    studentDb.collection("exams").where("status", "in", ["published", "locked"]).get()
  );
  await assertSucceeds(
    studentDb.collection("exams").doc("exam_1").collection("questions").where("published", "==", true).get()
  );

  // Student MUST be denied reading or listing answer_keys
  await assertFails(studentDb.collection("answer_keys").doc("exam_1").get());
  await assertFails(studentDb.collection("answer_keys").get());
});

test("Locked submission cannot be unlocked by student; admin can unlock and override marks", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 4000);
  const studentDb = testEnv.authenticatedContext(STUDENT_UID).firestore();
  const otherDb = testEnv.authenticatedContext(OTHER_STUDENT_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("exams").doc("exam_1").set({
      titleEn: "Math Test",
      titleBn: "গণিত পরীক্ষা",
      subject: "Mathematics",
      semester: "Semester 1",
      examDate: "2026-11-25",
      durationMinutes: 30,
      passPercentage: 40,
      status: "published",
      teacherId: TEACHER_UID,
      teacherName: "Prof. Sen",
      questionCount: 1,
      totalMarks: 10,
      allowEnglish: true,
      allowBengali: true,
      createdAt: now,
      updatedAt: now,
    });
  });

  // Student creates submission
  await assertSucceeds(
    studentDb.collection("submissions").doc("exam_1_student_303").set({
      examId: "exam_1",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      semester: "Semester 1",
      language: "bn",
      answers: { q1: "A" },
      status: "in_progress",
      violationCount: 0,
      startedAt: now,
      updatedAt: now,
    })
  );

  // Cross-user read denied
  await assertFails(otherDb.collection("submissions").doc("exam_1_student_303").get());

  // Violation locks submission
  await assertSucceeds(
    studentDb.collection("submissions").doc("exam_1_student_303").update({
      status: "locked",
      violationCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Student cannot unlock their own locked submission
  await assertFails(
    studentDb.collection("submissions").doc("exam_1_student_303").update({
      status: "in_progress",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Admin can unlock
  await assertSucceeds(
    adminDb.collection("submissions").doc("exam_1_student_303").update({
      status: "in_progress",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Teacher cannot delete exams, unlock violations, or edit settings; Admin can and rankings enforce RBAC", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 4000);
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const studentDb = testEnv.authenticatedContext(STUDENT_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("exams").doc("exam_rbac").set({
      titleEn: "RBAC Exam",
      titleBn: "পরীক্ষা",
      subject: "Computer Science",
      semester: "Semester 3",
      examDate: "2026-11-28",
      durationMinutes: 45,
      passPercentage: 40,
      status: "published",
      teacherId: TEACHER_UID,
      teacherName: "Prof. Sen",
      questionCount: 1,
      totalMarks: 10,
      allowEnglish: true,
      allowBengali: false,
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("violations").doc("viol_1").set({
      examId: "exam_rbac",
      examTitle: "RBAC Exam",
      submissionId: "exam_rbac_student_303",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      semester: "Semester 3",
      violationType: "APP_SWITCH",
      status: "locked",
      createdAt: now,
      updatedAt: now,
    });
  });

  // Teacher CANNOT delete exams, resolve violations, or edit global settings
  await assertFails(teacherDb.collection("exams").doc("exam_rbac").delete());
  await assertFails(
    teacherDb.collection("violations").doc("viol_1").update({
      status: "unlocked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    teacherDb.collection("settings").doc("institute").set({
      instituteName: "Vidyasagar Institute",
      defaultDurationMinutes: 45,
      allowEnglish: true,
      allowBengali: true,
      autoTranslateBilingual: false,
      preferredLanguage: "bn",
      antiCheatStrictMode: false,
      autoLockOnSwitch: false,
      passPercentage: 40,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Admin CAN update settings with translation/language preferences, write rankings, and delete exams
  await assertSucceeds(
    adminDb.collection("settings").doc("institute").set({
      instituteName: "Vidyasagar Institute",
      defaultDurationMinutes: 45,
      allowEnglish: true,
      allowBengali: true,
      autoTranslateBilingual: false,
      preferredLanguage: "bn",
      antiCheatStrictMode: true,
      autoLockOnSwitch: true,
      passPercentage: 40,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    teacherDb.collection("rankings").doc("exam_rbac_student_303").set({
      examId: "exam_rbac",
      examTitle: "RBAC Exam",
      subject: "Computer Science",
      semester: "Semester 3",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      finalMarks: 9,
      totalMarks: 10,
      percentage: 90,
      examRank: 1,
      subjectRank: 1,
      published: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Student can read published rankings (own & class leaderboard), CANNOT read unpublished/unfiltered or write rankings
  await assertSucceeds(
    studentDb.collection("rankings").where("published", "==", true).get()
  );
  await assertSucceeds(
    studentDb.collection("rankings").where("studentId", "==", STUDENT_UID).where("published", "==", true).get()
  );
  await assertFails(studentDb.collection("rankings").where("published", "==", false).get());
  await assertFails(studentDb.collection("rankings").get());
  await assertFails(
    studentDb.collection("rankings").doc("exam_rbac_student_303").set({
      examId: "exam_rbac",
      examTitle: "RBAC Exam",
      subject: "Computer Science",
      semester: "Semester 3",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      finalMarks: 10,
      totalMarks: 10,
      percentage: 100,
      examRank: 1,
      subjectRank: 1,
      published: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Student can create/update/read ONLY students/{uid}; students/student_primary or other student IDs MUST fail
  await assertFails(
    studentDb.collection("students").doc("student_primary").set({
      userId: "student_primary",
      fullName: "Aarav Roy",
      semester: "Semester 3",
      email: "student@example.com",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    adminDb.collection("students").doc("student_primary").set({
      userId: "student_primary",
      fullName: "Admin As Student",
      semester: "Semester 3",
      email: "dasguptakoushik682@gmail.com",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    studentDb.collection("students").doc(STUDENT_UID).set({
      userId: STUDENT_UID,
      fullName: "Aarav Roy",
      semester: "Semester 3",
      rollNumber: "VSI-303",
      email: "student@example.com",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(studentDb.collection("students").doc(STUDENT_UID).get());
  await assertSucceeds(
    studentDb.collection("students").doc(STUDENT_UID).update({
      fullName: "Aarav Sen",
      semester: "Semester 4",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(studentDb.collection("students").doc(OTHER_STUDENT_UID).get());
  await assertFails(studentDb.collection("students").get());

  await assertSucceeds(adminDb.collection("exams").doc("exam_rbac").delete());
});

test("Teachers and Admins can manage question_bank while Students are strictly denied", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 2000);
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();
  const studentDb = testEnv.authenticatedContext(STUDENT_UID).firestore();

  await assertSucceeds(
    teacherDb.collection("question_bank").doc("qb_1").set({
      teacherId: TEACHER_UID,
      subject: "Physics",
      semester: "Semester 1",
      setName: "Mechanics Set A",
      questionEn: "What is the SI unit of force?",
      questionBn: "বলের এসআই একক কী?",
      optionAEn: "Newton",
      optionABn: "নিউটন",
      optionBEn: "Joule",
      optionBBn: "জুল",
      optionCEn: "Watt",
      optionCBn: "ওয়াট",
      optionDEn: "Pascal",
      optionDBn: "প্যাসকেল",
      correctOption: "A",
      marks: 2,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(teacherDb.collection("question_bank").get());
  await assertFails(studentDb.collection("question_bank").get());
  await assertFails(studentDb.collection("question_bank").doc("qb_1").get());
});

test("Bilingual exam with instructionsEn/instructionsBn succeeds; published General exam without Bengali title fails", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 2000);
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();

  await assertSucceeds(
    teacherDb.collection("exams").doc("exam_java_bilingual").set({
      titleEn: "Java Fundamentals Quiz",
      titleBn: "জাভা মৌলিক কুইজ",
      subject: "Computer Science",
      semester: "Semester 1",
      examDate: "2026-11-29",
      durationMinutes: 30,
      passPercentage: 40,
      status: "published",
      teacherId: TEACHER_UID,
      teacherName: "Prof. Sen",
      questionCount: 1,
      totalMarks: 2,
      allowEnglish: true,
      allowBengali: true,
      instructionsEn: "Answer all questions carefully.",
      instructionsBn: "সব প্রশ্নের উত্তর মনোযোগ সহকারে দিন।",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Publishing a General Subject exam (allowEnglish && allowBengali) with empty Bengali title must fail
  await assertFails(
    teacherDb.collection("exams").doc("exam_missing_bn").set({
      titleEn: "Java Untranslated Quiz",
      titleBn: "",
      subject: "Computer Science",
      semester: "Semester 1",
      examDate: "2026-11-29",
      durationMinutes: 30,
      passPercentage: 40,
      status: "published",
      teacherId: TEACHER_UID,
      teacherName: "Prof. Sen",
      questionCount: 1,
      totalMarks: 2,
      allowEnglish: true,
      allowBengali: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Results and overrideLogs are strictly private per student even when published; staff can read all", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 3000);
  const studentDb = testEnv.authenticatedContext(STUDENT_UID).firestore();
  const otherDb = testEnv.authenticatedContext(OTHER_STUDENT_UID).firestore();
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("results").doc("exam_1_student_303").set({
      examId: "exam_1",
      examTitle: "Physics Midterm",
      subject: "Physics",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      semester: "Semester 1",
      totalQuestions: 2,
      correctCount: 2,
      incorrectCount: 0,
      originalMarks: 10,
      finalMarks: 12,
      totalMarks: 10,
      percentage: 100,
      rank: 1,
      status: "passed",
      published: true,
      overrideLogs: [
        {
          originalMarks: 10,
          updatedMarks: 12,
          delta: 2,
          mode: "Bonus Marks",
          reason: "Grace adjustment",
          adminName: "Principal Admin",
          adminId: ADMIN_UID,
          timestampMillis: Date.now() - 2000,
        },
      ],
      createdAt: now,
      updatedAt: now,
    });
  });

  // Owning student can read their own result via doc get or studentId-scoped list
  await assertSucceeds(studentDb.collection("results").doc("exam_1_student_303").get());
  await assertSucceeds(studentDb.collection("results").where("studentId", "==", STUDENT_UID).get());

  // Other student CANNOT read or list another student's result even though published == true
  await assertFails(otherDb.collection("results").doc("exam_1_student_303").get());
  await assertFails(otherDb.collection("results").where("published", "==", true).get());
  await assertFails(otherDb.collection("results").get());
  await assertFails(studentDb.collection("results").get());

  // Teacher & Admin can read all results
  await assertSucceeds(teacherDb.collection("results").get());
  await assertSucceeds(adminDb.collection("results").get());
});

test("Cross-device evaluation, admin submission control preservation, and cascade delete enforce RBAC", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 5000);
  const studentDb = testEnv.authenticatedContext(STUDENT_UID).firestore();
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("exams").doc("exam_cas").set({
      titleEn: "Cascade Exam",
      titleBn: "ক্যাসকেড পরীক্ষা",
      subject: "Physics",
      semester: "Semester 1",
      examDate: "2026-11-30",
      durationMinutes: 30,
      passPercentage: 40,
      status: "published",
      teacherId: TEACHER_UID,
      teacherName: "Prof. Sen",
      questionCount: 1,
      totalMarks: 5,
      allowEnglish: true,
      allowBengali: true,
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("exams").doc("exam_cas").collection("questions").doc("q1").set({
      examId: "exam_cas",
      teacherId: TEACHER_UID,
      published: true,
      orderIndex: 0,
      questionEn: "Unit of work?",
      questionBn: "কাজের একক কী?",
      marks: 5,
      options: [
        { key: "A", textEn: "Joule", textBn: "জুল" },
        { key: "B", textEn: "Watt", textBn: "ওয়াট" },
        { key: "C", textEn: "Newton", textBn: "নিউটন" },
        { key: "D", textEn: "Ohm", textBn: "ওহম" },
      ],
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("answer_keys").doc("exam_cas").set({
      examId: "exam_cas",
      teacherId: TEACHER_UID,
      answers: { q1: "A" },
      createdAt: now,
      updatedAt: now,
    });
  });

  // Initial submission create with status != in_progress MUST fail per rules
  await assertFails(
    studentDb.collection("submissions").doc("exam_cas_student_303").set({
      examId: "exam_cas",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      semester: "Semester 1",
      language: "en",
      answers: { q1: "A" },
      status: "submitted",
      violationCount: 0,
      startedAt: now,
      submittedAt: new Date(Date.now() - 2000),
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  await assertSucceeds(
    studentDb.collection("submissions").doc("exam_cas_student_303").set({
      examId: "exam_cas",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      semester: "Semester 1",
      language: "en",
      answers: { q1: "A" },
      status: "in_progress",
      violationCount: 0,
      startedAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    studentDb.collection("submissions").doc("exam_cas_student_303").update({
      status: "submitted",
      submittedAt: new Date(Date.now() - 1500),
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  await assertSucceeds(
    studentDb.collection("results").doc("exam_cas_student_303").set({
      examId: "exam_cas",
      examTitle: "Cascade Exam",
      subject: "Physics",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      semester: "Semester 1",
      totalQuestions: 1,
      correctCount: 0,
      incorrectCount: 0,
      originalMarks: 0,
      finalMarks: 0,
      totalMarks: 5,
      percentage: 0,
      rank: 0,
      status: "submitted",
      published: false,
      overrideLogs: [],
      createdAt: now,
      updatedAt: now,
    })
  );

  // Admin cannot overwrite studentId or startedAt, CAN unlock/continue/submit another student's submission
  await assertFails(
    adminDb.collection("submissions").doc("exam_cas_student_303").update({
      studentId: ADMIN_UID,
      status: "in_progress",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("submissions").doc("exam_cas_student_303").update({
      status: "in_progress",
      violationCount: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("submissions").doc("exam_cas_student_303").update({
      status: "submitted",
      submittedAt: new Date(Date.now() - 800),
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Teacher evaluates submitted work: transitions submission -> evaluated & writes result preserving createdAt
  await assertSucceeds(
    teacherDb.collection("submissions").doc("exam_cas_student_303").update({
      status: "evaluated",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    teacherDb.collection("results").doc("exam_cas_student_303").update({
      examId: "exam_cas",
      examTitle: "Cascade Exam",
      subject: "Physics",
      studentId: STUDENT_UID,
      studentName: "Aarav Roy",
      semester: "Semester 1",
      totalQuestions: 1,
      correctCount: 1,
      incorrectCount: 0,
      originalMarks: 5,
      finalMarks: 5,
      totalMarks: 5,
      percentage: 100,
      rank: 1,
      status: "passed",
      published: true,
      overrideLogs: [],
      createdAt: now,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Admin can add a new question to an existing teacher's exam preserving teacherId
  await assertSucceeds(
    adminDb.collection("exams").doc("exam_cas").collection("questions").doc("q2_admin_added").set({
      examId: "exam_cas",
      teacherId: TEACHER_UID,
      published: true,
      orderIndex: 1,
      questionEn: "Unit of power?",
      questionBn: "ক্ষমতার একক কী?",
      marks: 5,
      options: [
        { key: "A", textEn: "Watt", textBn: "ওয়াট" },
        { key: "B", textEn: "Joule", textBn: "জুল" },
        { key: "C", textEn: "Volt", textBn: "ভোল্ট" },
        { key: "D", textEn: "Ampere", textBn: "অ্যাম্পিয়ার" },
      ],
      createdAt: now,
      updatedAt: now,
    })
  );

  // Admin cascade deletes exam + question + answer_key + submission + result
  await assertSucceeds(adminDb.collection("exams").doc("exam_cas").collection("questions").doc("q2_admin_added").delete());
  await assertSucceeds(adminDb.collection("exams").doc("exam_cas").collection("questions").doc("q1").delete());
  await assertSucceeds(adminDb.collection("answer_keys").doc("exam_cas").delete());
  await assertSucceeds(adminDb.collection("submissions").doc("exam_cas_student_303").delete());
  await assertSucceeds(adminDb.collection("results").doc("exam_cas_student_303").delete());
  await assertSucceeds(adminDb.collection("exams").doc("exam_cas").delete());
});

test("Translation cache allows staff write & signed-in read while blocking students and unauthenticated access", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 2000);
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const studentDb = testEnv.authenticatedContext(STUDENT_UID).firestore();
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();

  const cacheKey = "cache_what_is_java_en_bn";
  const entry = {
    cacheKey,
    sourceLang: "en",
    targetLang: "bn",
    sourceText: "What is Java?",
    translatedText: "জাভা কী?",
    engineUsed: "Local (On-Device)",
    createdBy: TEACHER_UID,
    createdAt: now,
    updatedAt: now,
  };

  // Unauthenticated read/write denied
  await assertFails(unauthDb.collection("translation_cache").doc(cacheKey).get());
  await assertFails(unauthDb.collection("translation_cache").doc(cacheKey).set(entry));

  // Student CANNOT write to translation_cache
  await assertFails(
    studentDb.collection("translation_cache").doc(cacheKey).set({
      ...entry,
      createdBy: STUDENT_UID,
    })
  );

  // Teacher CAN write valid translation_cache entry
  await assertSucceeds(teacherDb.collection("translation_cache").doc(cacheKey).set(entry));

  // Signed-in student & teacher CAN read cached translation
  await assertSucceeds(studentDb.collection("translation_cache").doc(cacheKey).get());
  await assertSucceeds(teacherDb.collection("translation_cache").doc(cacheKey).get());

  // Teacher CANNOT delete cache entry, Admin CAN
  await assertFails(teacherDb.collection("translation_cache").doc(cacheKey).delete());
  await assertSucceeds(adminDb.collection("translation_cache").doc(cacheKey).delete());
});

test("Profile pictures (photoUrl) and admin_invites administrator addition enforce ownership and RBAC", async () => {
  await seedRoles();
  const now = new Date(Date.now() - 2000);
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "dasguptakoushik682@gmail.com",
    email_verified: true,
  }).firestore();
  const teacherDb = testEnv.authenticatedContext(TEACHER_UID).firestore();
  const studentDb = testEnv.authenticatedContext(STUDENT_UID, {
    email: "student@example.com",
    email_verified: true,
  }).firestore();
  const invitedUid = "invited_admin_909";
  const invitedEmail = "newadmin@vidyasagar.edu";
  const invitedDb = testEnv.authenticatedContext(invitedUid, {
    email: invitedEmail,
    email_verified: true,
  }).firestore();

  // Student can create & update own photoUrl
  await assertSucceeds(
    studentDb.collection("students").doc(STUDENT_UID).set({
      userId: STUDENT_UID,
      fullName: "Aarav Roy",
      semester: "Class X",
      email: "student@example.com",
      photoUrl: "https://example.com/a1.jpg",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    studentDb.collection("students").doc(STUDENT_UID).update({
      photoUrl: "https://example.com/a2.jpg",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Teacher can update own photoUrl only, cannot approve/alter department directly
  await assertSucceeds(
    teacherDb.collection("teachers").doc(TEACHER_UID).update({
      photoUrl: "https://example.com/t1.jpg",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    teacherDb.collection("teachers").doc(TEACHER_UID).update({
      department: "Principal Office",
      photoUrl: "https://example.com/t1.jpg",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Non-admin cannot invite an Admin
  await assertFails(
    studentDb.collection("admin_invites").doc(invitedEmail).set({
      email: invitedEmail,
      fullName: "Sub-Admin",
      invitedBy: STUDENT_UID,
      createdAt: now,
    })
  );

  // Admin can invite another Admin by email
  await assertSucceeds(
    adminDb.collection("admin_invites").doc(invitedEmail).set({
      email: invitedEmail,
      fullName: "Dr. Mitra",
      invitedBy: ADMIN_UID,
      createdAt: now,
    })
  );

  // Uninvited student cannot create admin doc; invited user CAN bootstrap their admin + user doc
  await assertFails(
    studentDb.collection("admins").doc(STUDENT_UID).set({
      userId: STUDENT_UID,
      email: "student@example.com",
      fullName: "Rogue Admin",
      createdAt: now,
    })
  );
  await assertSucceeds(
    invitedDb.collection("admins").doc(invitedUid).set({
      userId: invitedUid,
      email: invitedEmail,
      fullName: "Dr. Mitra",
      createdAt: now,
    })
  );
  await assertSucceeds(
    invitedDb.collection("users").doc(invitedUid).set({
      userId: invitedUid,
      email: invitedEmail,
      displayName: "Dr. Mitra",
      role: "admin",
      preferredLanguage: "en",
      createdAt: now,
      updatedAt: now,
    })
  );
});


