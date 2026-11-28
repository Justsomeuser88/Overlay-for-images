const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_user_1";
const RECEIVER_UID = "receiver_user_2";
const INTRUDER_UID = "intruder_user_3";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validCreatePayload(uid, nowOffsetMs = 10000) {
  const ts = new Date(Date.now() - nowOffsetMs);
  return {
    adminUid: uid,
    adminDeviceName: "Pixel 8 Pro",
    receiverUid: "",
    receiverDeviceName: "",
    status: "waiting",
    overlayActive: false,
    imageBase64: "",
    imageVersion: 0,
    createdAt: ts,
    updatedAt: ts,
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

test("Unauthenticated user cannot read or create remote rooms", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("remote_rooms").doc("ABC123").get());
  await assertFails(unauthDb.collection("remote_rooms").get());
  await assertFails(
    unauthDb.collection("remote_rooms").doc("ABC123").set(validCreatePayload(ADMIN_UID))
  );
});

test("Admin can create room, upload image, and Receiver can join; Admin toggles overlay and either can disconnect", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const receiverDb = testEnv.authenticatedContext(RECEIVER_UID).firestore();

  // 0. Looking up a non-existent valid room code succeeds cleanly (not-found check)
  const missingSnap = await assertSucceeds(receiverDb.collection("remote_rooms").doc("NOPE99").get());
  if (missingSnap.exists) {
    throw new Error("Expected NOPE99 document not to exist");
  }

  // 1. Admin creates waiting room (no @DocumentId 'id' key)
  await assertSucceeds(
    adminDb.collection("remote_rooms").doc("K7M9P2").set(validCreatePayload(ADMIN_UID))
  );

  // 2. Receiver looks up waiting room by exact pairing code and connects
  await assertSucceeds(receiverDb.collection("remote_rooms").doc("K7M9P2").get());
  await assertSucceeds(
    receiverDb.collection("remote_rooms").doc("K7M9P2").update({
      receiverUid: RECEIVER_UID,
      receiverDeviceName: "Galaxy S24",
      status: "connected",
      updatedAt: new Date(Date.now() - 5000),
    })
  );

  // 3. Admin uploads image (increments imageVersion)
  await assertSucceeds(
    adminDb.collection("remote_rooms").doc("K7M9P2").update({
      imageBase64: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB",
      imageVersion: 1,
      overlayActive: false,
      updatedAt: new Date(Date.now() - 4000),
    })
  );

  // 4. Admin displays overlay immediately, then removes it
  await assertSucceeds(
    adminDb.collection("remote_rooms").doc("K7M9P2").update({
      overlayActive: true,
      updatedAt: new Date(Date.now() - 3000),
    })
  );
  await assertSucceeds(
    adminDb.collection("remote_rooms").doc("K7M9P2").update({
      overlayActive: false,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // 5. Receiver logs out / disconnects (terminal state)
  await assertSucceeds(
    receiverDb.collection("remote_rooms").doc("K7M9P2").update({
      status: "disconnected",
      overlayActive: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // 6. Terminal state lock: no further updates allowed after disconnect
  await assertFails(
    adminDb.collection("remote_rooms").doc("K7M9P2").update({
      overlayActive: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Security bounds: intruder cannot read connected room, toggle overlay, or hijack", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const receiverDb = testEnv.authenticatedContext(RECEIVER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();

  await assertSucceeds(
    adminDb.collection("remote_rooms").doc("ZX89CV").set(validCreatePayload(ADMIN_UID))
  );
  await assertSucceeds(
    receiverDb.collection("remote_rooms").doc("ZX89CV").update({
      receiverUid: RECEIVER_UID,
      receiverDeviceName: "OnePlus 12",
      status: "connected",
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Intruder cannot read connected room or update it
  await assertFails(intruderDb.collection("remote_rooms").doc("ZX89CV").get());
  await assertFails(
    intruderDb.collection("remote_rooms").doc("ZX89CV").update({
      overlayActive: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Receiver cannot toggle overlayActive or upload image
  await assertFails(
    receiverDb.collection("remote_rooms").doc("ZX89CV").update({
      overlayActive: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    receiverDb.collection("remote_rooms").doc("ZX89CV").update({
      imageBase64: "fake",
      imageVersion: 1,
      overlayActive: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Red Team validation: rejects extra fields, invalid room ID, future timestamps, and unfiltered list", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();

  // Reject invalid room ID (lowercase or too short)
  await assertFails(
    adminDb.collection("remote_rooms").doc("abc").set(validCreatePayload(ADMIN_UID))
  );

  // Reject ghost field / @DocumentId 'id' key
  await assertFails(
    adminDb.collection("remote_rooms").doc("QWE123").set({
      ...validCreatePayload(ADMIN_UID),
      id: "QWE123",
    })
  );

  // Reject future timestamp
  const future = new Date(Date.now() + 60000);
  await assertFails(
    adminDb.collection("remote_rooms").doc("QWE456").set({
      ...validCreatePayload(ADMIN_UID),
      createdAt: future,
      updatedAt: future,
    })
  );

  // Reject unfiltered collection list
  await assertFails(adminDb.collection("remote_rooms").get());

  // Scoped list query matching adminUid succeeds
  await assertSucceeds(
    adminDb.collection("remote_rooms").doc("QWE789").set(validCreatePayload(ADMIN_UID))
  );
  await assertSucceeds(
    adminDb.collection("remote_rooms").where("adminUid", "==", ADMIN_UID).get()
  );
});
