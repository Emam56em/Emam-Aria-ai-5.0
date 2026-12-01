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

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated user: denied all reads and writes on sessions and messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("sessions").doc("session_1").set({
      userId: ALICE_UID,
      title: "Hello Aria",
      preview: "Hi",
      languageMode: "AUTO",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("session_1")
      .collection("messages")
      .get()
  );
});

test("Authenticated owner: Kotlin session and message create, query, and partial updates succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  const sessionRef = aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("session_1");

  // Mirror Kotlin createSession payload (NO @DocumentId `id` key)
  await assertSucceeds(
    sessionRef.set({
      userId: ALICE_UID,
      title: "বাংলায় কোডিং সহায়তা",
      preview: "",
      languageMode: "AUTO",
      messageCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Mirror Kotlin message create payload
  const msgRef = sessionRef.collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      sessionId: "session_1",
      role: "USER",
      content: "আমাকে Jetpack Compose সম্পর্কে বলো।",
      status: "COMPLETED",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Mirror Kotlin session partial updates
  await assertSucceeds(
    sessionRef.update({
      title: "Jetpack Compose Guide",
      preview: "আমাকে Jetpack Compose সম্পর্কে বলো।",
      messageCount: 1,
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    sessionRef.update({
      languageMode: "BENGALI",
      updatedAt: updated,
    })
  );

  // Mirror Kotlin message update (content/status)
  await assertSucceeds(
    msgRef.update({
      content: "আমাকে Jetpack Compose এবং Material 3 সম্পর্কে বলো।",
      status: "COMPLETED",
      updatedAt: updated,
    })
  );

  // Mirror Kotlin queries
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").orderBy("updatedAt", "desc").get()
  );
  await assertSucceeds(
    sessionRef.collection("messages").orderBy("createdAt", "asc").get()
  );
});

test("Security & validation bounds: reject ghost fields, immutable edits, orphan messages, oversized strings, future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const future = new Date(Date.now() + 60000);

  // Orphan message without existing session must fail
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("missing_session")
      .collection("messages")
      .doc("msg_orphan")
      .set({
        userId: ALICE_UID,
        sessionId: "missing_session",
        role: "USER",
        content: "Orphan",
        status: "COMPLETED",
        createdAt: past,
        updatedAt: past,
      })
  );

  // Extra `id` field must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("bad_id_session").set({
      id: "bad_id_session",
      userId: ALICE_UID,
      title: "Test",
      preview: "",
      languageMode: "AUTO",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Invalid languageMode must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("bad_lang_session").set({
      userId: ALICE_UID,
      title: "Test",
      preview: "",
      languageMode: "KLINGON",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Future timestamp must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("future_session").set({
      userId: ALICE_UID,
      title: "Test",
      preview: "",
      languageMode: "AUTO",
      messageCount: 0,
      createdAt: future,
      updatedAt: future,
    })
  );

  // Create valid session to test immutable field & ghost field updates
  const validSession = aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("session_valid");
  await assertSucceeds(
    validSession.set({
      userId: ALICE_UID,
      title: "Valid",
      preview: "",
      languageMode: "AUTO",
      messageCount: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Immutable createdAt change must fail
  await assertFails(
    validSession.update({
      title: "Updated",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow/ghost field update must fail
  await assertFails(
    validSession.update({
      title: "Updated",
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Cross-user isolation: Bob cannot read, list, write, or delete Alice's sessions or messages", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const adminDb = context.firestore();
    const past = new Date(Date.now() - 10000);
    await adminDb.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_s1").set({
      userId: ALICE_UID,
      title: "Alice Private Chat",
      preview: "Secret",
      languageMode: "AUTO",
      messageCount: 1,
      createdAt: past,
      updatedAt: past,
    });
    await adminDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("alice_s1")
      .collection("messages")
      .doc("alice_m1")
      .set({
        userId: ALICE_UID,
        sessionId: "alice_s1",
        role: "USER",
        content: "Private prompt",
        status: "COMPLETED",
        createdAt: past,
        updatedAt: past,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_s1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_s1").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_s1").delete());
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("alice_s1")
      .collection("messages")
      .get()
  );
});
