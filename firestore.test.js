const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_jarvis_123";
const BOB_UID = "bob_jarvis_456";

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

test("Unauthenticated users cannot read or write memories, facts, or holograms", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/memories`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/facts`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/holograms`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").set({
      userId: ALICE_UID,
      speaker: "USER",
      text: "Hello Jarvis",
      createdAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, list, and delete verbatim memory turns; updates & ghost fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").set({
      userId: ALICE_UID,
      speaker: "USER",
      text: "Call Mom and remember I prefer dark mode.",
      contextApp: "Jarvis Core",
      actionType: "CALL_CONTACT",
      createdAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/memories`).get());

  // Update is forbidden on immutable verbatim turns
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").update({
      text: "Altered memory",
    })
  );

  // Reject @DocumentId `id` field or ghost field
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_2").set({
      id: "mem_2",
      userId: ALICE_UID,
      speaker: "JARVIS",
      text: "Calling Mom now.",
      createdAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_3").set({
      userId: ALICE_UID,
      speaker: "USER",
      text: "Future message",
      createdAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/memories`).doc("mem_1").delete()
  );
});

test("Owner can create and partially update facts; cross-user access denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/facts`).doc("fact_1").set({
      userId: ALICE_UID,
      fact: "Prefers espresso with oat milk",
      category: "PREFERENCE",
      sourceText: "Remember I always drink espresso with oat milk",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/facts`).doc("fact_1").update({
      fact: "Prefers double espresso with oat milk",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Immutable createdAt mutation fails
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/facts`).doc("fact_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read/write denied
  await assertFails(bobDb.collection(`users/${ALICE_UID}/facts`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/facts`).doc("fact_1").get()
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/facts`).doc("fact_1").update({
      fact: "Tampered",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can create, update parts, and list 3D hologram builds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  const sampleParts = [
    {
      id: "part_chassis",
      name: "Carbon Unibody Frame",
      role: "Primary structural frame",
      shape: "BOX",
      material: "CARBON_FIBER",
      colorHex: "#00E5FF",
      px: 0,
      py: 0,
      pz: 0,
      sx: 1.2,
      sy: 0.3,
      sz: 1.2,
      rx: 0,
      ry: 0,
      rz: 0,
    },
  ];

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/holograms`).doc("holo_drone").set({
      userId: ALICE_UID,
      productName: "Recon Quadcopter Drone",
      category: "Aerial Robotics",
      summary: "Modular carbon-fiber quadcopter with swappable propulsion.",
      parts: sampleParts,
      modificationCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/holograms`).doc("holo_drone").update({
      parts: [
        {
          ...sampleParts[0],
          name: "Titanium Reinforced Frame",
          material: "TITANIUM",
          colorHex: "#FFB020",
        },
      ],
      modificationCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Empty parts list rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/holograms`).doc("holo_empty").set({
      userId: ALICE_UID,
      productName: "Empty",
      category: "None",
      summary: "Invalid",
      parts: [],
      modificationCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob cannot access Alice's holograms
  await assertFails(bobDb.collection(`users/${ALICE_UID}/holograms`).get());
});
