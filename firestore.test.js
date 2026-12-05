const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("datasets").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("datasets").doc("ds_1").set({
      userId: ALICE_UID,
      name: "Test",
      sourceFormat: "CSV",
      rowCount: 10,
      columnCount: 3,
      originalSizeBytes: 512,
      qualityScore: 95.0,
      cleaningApplied: false,
      columnsSummary: "[]",
      sampleRowsJson: "[]",
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("User profile: owner create, partial update, cross-user deny, ghost field deny", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Analyst",
      email: "alice@example.com",
      preferredTheme: "DARK",
      resourceMode: "AUTO",
      aiNarratorEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredTheme: "LIGHT",
      resourceMode: "LIGHTWEIGHT_8GB",
      aiNarratorEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user read/write must fail
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow update with ghost field must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Future timestamp tampering must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredTheme: "DARK",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Datasets subcollection: Kotlin create/update/list parity and @DocumentId guard", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("datasets")
      .doc("ds_ecommerce_01")
      .set({
        userId: ALICE_UID,
        name: "E-Commerce Revenue",
        sourceFormat: "BUILTIN",
        rowCount: 120,
        columnCount: 8,
        originalSizeBytes: 12400,
        qualityScore: 88.5,
        cleaningApplied: false,
        columnsSummary: "[{\"name\":\"revenue\"}]",
        sampleRowsJson: "[]",
        createdAt: created,
        updatedAt: created,
      })
  );

  // List subcollection succeeds for owner (including unfiltered collection query)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("datasets").get()
  );

  // Partial cleaning update succeeds
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("datasets")
      .doc("ds_ecommerce_01")
      .update({
        cleaningApplied: true,
        qualityScore: 98.2,
        cleanedRowCount: 118,
        cleanedSummary: "Trimmed 4 cells, imputed 2 nulls",
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  // Allow JSONL, XLSX, and TXT formats matching client parser & rules allowlist
  for (const fmt of ["JSONL", "XLSX", "TXT"]) {
    await assertSucceeds(
      aliceDb
        .collection("users")
        .doc(ALICE_UID)
        .collection("datasets")
        .doc(`ds_${fmt.toLowerCase()}`)
        .set({
          userId: ALICE_UID,
          name: `Dataset ${fmt}`,
          sourceFormat: fmt,
          rowCount: 10,
          columnCount: 2,
          originalSizeBytes: 256,
          qualityScore: 99.0,
          cleaningApplied: false,
          columnsSummary: "[]",
          sampleRowsJson: "[]",
          createdAt: created,
          updatedAt: created,
        })
    );
  }

  // Reject unsupported sourceFormat
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("datasets")
      .doc("ds_bad_fmt")
      .set({
        userId: ALICE_UID,
        name: "Bad Format",
        sourceFormat: "XLS",
        rowCount: 10,
        columnCount: 2,
        originalSizeBytes: 256,
        qualityScore: 99.0,
        cleaningApplied: false,
        columnsSummary: "[]",
        sampleRowsJson: "[]",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject `@DocumentId` `id` field in create payload
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("datasets")
      .doc("ds_bad_id")
      .set({
        id: "ds_bad_id",
        userId: ALICE_UID,
        name: "Invalid",
        sourceFormat: "CSV",
        rowCount: 1,
        columnCount: 1,
        originalSizeBytes: 10,
        qualityScore: 100,
        cleaningApplied: false,
        columnsSummary: "[]",
        sampleRowsJson: "[]",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject cross-user list/read/write
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("datasets").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("datasets")
      .doc("ds_ecommerce_01")
      .delete()
  );
});

test("Pipelines, Analyses, and ChatMessages subcollections: strict validation & isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 4000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("pipelines")
      .doc("pipe_1")
      .set({
        userId: ALICE_UID,
        name: "Standardize & Normalize",
        description: "Trim strings, drop duplicates, min-max scale revenue",
        datasetId: "ds_ecommerce_01",
        stepsJson: "[]",
        status: "COMPLETED",
        lastRunRowCount: 118,
        lineageSummary: "ds_ecommerce_01 -> pipe_1 -> 118 rows",
        runCount: 1,
        createdAt: ts,
        updatedAt: ts,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("analyses")
      .doc("run_1")
      .set({
        userId: ALICE_UID,
        datasetId: "ds_ecommerce_01",
        datasetName: "E-Commerce Revenue",
        status: "COMPLETED",
        qualityScore: 98.2,
        bestModelName: "Ridge Regression",
        bestModelMetric: "R2=0.89",
        executiveSummary: "Revenue correlates strongly with order frequency.",
        reportMarkdown: "# Executive Report",
        agentStatusesJson: "[]",
        createdAt: ts,
        updatedAt: ts,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("chat_messages")
      .doc("msg_1")
      .set({
        userId: ALICE_UID,
        datasetId: "ds_ecommerce_01",
        role: "USER",
        content: "Find top revenue regions",
        createdAt: ts,
      })
  );

  // Immutable chat messages cannot be updated
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("chat_messages")
      .doc("msg_1")
      .update({ content: "Edited" })
  );

  // Cross-user read denied on all subcollections
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("pipelines").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("analyses").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("chat_messages").get()
  );
});
