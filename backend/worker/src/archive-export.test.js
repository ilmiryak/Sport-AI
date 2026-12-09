import test from "node:test";
import assert from "node:assert/strict";
import { buildExcelXml, createExcelArchive, validateArchiveRange } from "./archive-export.js";

test("default export period is one year and includes the end date", () => {
  const range = validateArchiveRange();
  assert.equal(range.from, "2025-12-10");
  assert.equal(range.to, "2026-12-10");
  assert.equal(range.endExclusiveUtc, "2026-12-11T00:00:00.000Z");
});

test("date range validation rejects invalid, reversed and oversized ranges", () => {
  assert.throws(() => validateArchiveRange("2026-02-30", "2026-03-01"), /invalid_date_range/);
  assert.throws(() => validateArchiveRange("2026-03-02", "2026-03-01"), /date_to_before_date_from/);
  assert.throws(() => validateArchiveRange("2025-01-01", "2026-01-02"), /date_range_exceeds_366_days/);
});

test("Excel XML contains three worksheets and escapes provider text", () => {
  const xml = buildExcelXml([
    { name: "Футбол", rows: [{ start_time_utc: "2026-01-01T10:00:00Z", league: "A & B", home_name: "<Home>", away_name: "Away", home_score: "2", away_score: "1", status: "FT", source: "SportAPI.ai" }] },
    { name: "Теннис", rows: [] },
    { name: "Хоккей", rows: [] },
  ]);
  assert.match(xml, /ss:Name="Футбол"/);
  assert.match(xml, /ss:Name="Теннис"/);
  assert.match(xml, /ss:Name="Хоккей"/);
  assert.match(xml, /A &amp; B/);
  assert.match(xml, /&lt;Home&gt;/);
  assert.match(xml, /2 — 1/);
  assert.match(xml, /ss:HRef="https:\/\/sportstatsapi.com"/);
  assert.match(xml, /Data: SportStatsAPI/);
});

test("export reads only D1 and returns separate counts for all three sports", async () => {
  const calls = [];
  const db = {
    prepare(sql) {
      return { bind(...values) { return { async all() {
        calls.push({ sql, values });
        return { results: values[0] === "football" ? [{ start_time_utc: "2026-01-01T10:00:00Z", home_name: "A", away_name: "B", home_score: "1", away_score: "0", status: "FT", source: "SportAPI.ai" }] : [] };
      } }; } };
    },
  };
  const result = await createExcelArchive(db);
  assert.equal(calls.length, 3);
  assert.deepEqual(result.counts, { "Футбол": 1, "Теннис": 0, "Хоккей": 0 });
  assert.match(result.xml, /ss:Name="Теннис"/);
  assert.match(result.xml, /ss:Name="Хоккей"/);
  assert.ok(calls.every((call) => call.sql.includes("ORDER BY start_time_utc ASC LIMIT ?")));
  assert.ok(calls.every((call) => call.values[1] === "2025-12-10T00:00:00.000Z"));
});

test("export refuses a missing D1 binding", async () => {
  await assert.rejects(() => createExcelArchive(null), /D1_binding_DB_not_configured/);
});
