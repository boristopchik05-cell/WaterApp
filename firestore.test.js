const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validSettings(uid, now = new Date(Date.now() - 1000)) {
  return {
    userId: uid,
    dailyGoalMl: 2200,
    goalMode: "auto",
    weightKg: 70,
    activityLevel: "medium",
    hotWeatherBonus: false,
    defaultCupMl: 250,
    remindersEnabled: true,
    intervalEnabled: true,
    intervalMinutes: 60,
    quietStartMinutes: 1350,
    quietEndMinutes: 450,
    scheduleEnabled: true,
    scheduledTimes: [510, 660, 840, 1020, 1200],
    skipWhenGoalMet: true,
    createdAt: now,
    updatedAt: now,
  };
}

function validWaterLog(uid, now = new Date(Date.now() - 1000)) {
  return {
    userId: uid,
    amountMl: 250,
    effectiveMl: 250,
    drinkType: "water",
    dateKey: "2026-12-25",
    loggedAtMillis: Date.now() - 1000,
    createdAt: now,
    updatedAt: now,
  };
}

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

test("Unauthenticated users cannot read or write settings or water logs", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("settings").doc("main").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("settings").doc("main").set(validSettings(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("water_logs").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("water_logs").doc("log_1").set(validWaterLog(ALICE_UID))
  );
});

test("Owner can create, read, and partially update settings; ghost fields and immutable mutations fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("main");
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(ref.set(validSettings(ALICE_UID, created)));
  await assertSucceeds(ref.get());
  await assertSucceeds(
    ref.update({
      dailyGoalMl: 2500,
      goalMode: "manual",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field
  await assertFails(
    ref.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject out-of-range goal
  await assertFails(
    ref.update({
      dailyGoalMl: 100,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    ref.update({
      dailyGoalMl: 2600,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Owner can create, list, update, and delete water logs; invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("water_logs");
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(col.get()); // Empty list succeeds
  await assertSucceeds(col.doc("log_1").set(validWaterLog(ALICE_UID, created)));
  await assertSucceeds(col.orderBy("loggedAtMillis", "desc").get());
  await assertSucceeds(
    col.doc("log_1").update({
      amountMl: 330,
      effectiveMl: 314,
      drinkType: "tea",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject @DocumentId `id` field inside payload
  await assertFails(
    col.doc("log_2").set({
      id: "log_2",
      ...validWaterLog(ALICE_UID, created),
    })
  );

  // Reject invalid drink type
  await assertFails(
    col.doc("log_3").set({
      ...validWaterLog(ALICE_UID, created),
      drinkType: "soda",
    })
  );

  // Reject bad dateKey format
  await assertFails(
    col.doc("log_4").set({
      ...validWaterLog(ALICE_UID, created),
      dateKey: "25-12-2026",
    })
  );

  // Reject oversized amount
  await assertFails(
    col.doc("log_5").set({
      ...validWaterLog(ALICE_UID, created),
      amountMl: 5000,
    })
  );

  await assertSucceeds(col.doc("log_1").delete());
});

test("Cross-user access to settings and water logs is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    const now = new Date(Date.now() - 10000);
    await db.collection("users").doc(BOB_UID).collection("settings").doc("main").set(validSettings(BOB_UID, now));
    await db.collection("users").doc(BOB_UID).collection("water_logs").doc("bob_log").set(validWaterLog(BOB_UID, now));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("settings").doc("main").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("settings").doc("main").update({
      dailyGoalMl: 1000,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("water_logs").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("water_logs").doc("bob_log").delete()
  );
});

test("User cannot spoof another userId inside their own subcollection document", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("water_logs").doc("spoof_1").set(validWaterLog(BOB_UID))
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("main").set(validSettings(BOB_UID))
  );
});
