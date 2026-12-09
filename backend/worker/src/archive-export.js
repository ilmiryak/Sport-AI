const DEFAULT_FROM = "2025-12-10";
const DEFAULT_TO = "2026-12-10";
const MAX_RANGE_DAYS = 366;
const MAX_ROWS_PER_SPORT = 10000;

function validDate(value) {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const parsed = new Date(`${value}T00:00:00.000Z`);
  return Number.isFinite(parsed.getTime()) && parsed.toISOString().slice(0, 10) === value;
}

export function validateArchiveRange(from = DEFAULT_FROM, to = DEFAULT_TO) {
  if (!validDate(from) || !validDate(to)) throw new Error("invalid_date_range");
  const start = Date.parse(`${from}T00:00:00.000Z`);
  const end = Date.parse(`${to}T00:00:00.000Z`);
  if (end < start) throw new Error("date_to_before_date_from");
  const days = Math.floor((end - start) / 86400000) + 1;
  if (days > MAX_RANGE_DAYS) throw new Error("date_range_exceeds_366_days");
  const exclusiveEnd = new Date(end + 86400000).toISOString();
  return { from, to, startUtc: `${from}T00:00:00.000Z`, endExclusiveUtc: exclusiveEnd };
}

function xmlEscape(value) {
  return String(value ?? "").replaceAll("&", "&amp;").replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;").replaceAll('"', "&quot;").replaceAll("'", "&apos;");
}

function cell(value) {
  return `<Cell><Data ss:Type="String">${xmlEscape(value)}</Data></Cell>`;
}

function worksheet(name, rows) {
  const headers = ["Дата (UTC)", "Турнир", "Хозяева", "Гости", "Счёт", "Статус", "Исход", "Источник", "Детализация счёта"];
  const header = `<Row>${headers.map(cell).join("")}</Row>`;
  const body = rows.map((row) => {
    const score = row.home_score == null || row.away_score == null ? "" : `${row.home_score} — ${row.away_score}`;
    return `<Row>${[
      row.start_time_utc, row.league, row.home_name, row.away_name, score,
      row.status, row.outcome, row.source, row.score_detail_json,
    ].map(cell).join("")}</Row>`;
  }).join("");
  const attribution = name === "Хоккей" ? `<Row><Cell ss:HRef="https://sportstatsapi.com"><Data ss:Type="String">Data: SportStatsAPI</Data></Cell></Row>` : "";
  return `<Worksheet ss:Name="${xmlEscape(name)}"><Table>${header}${body}${attribution}</Table></Worksheet>`;
}

export function buildExcelXml(sheets) {
  const content = sheets.map(({ name, rows }) => worksheet(name, rows)).join("");
  return `<?xml version="1.0" encoding="UTF-8"?><?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:o="urn:schemas-microsoft-com:office:office" xmlns:x="urn:schemas-microsoft-com:office:excel" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet" xmlns:html="http://www.w3.org/TR/REC-html40">${content}</Workbook>`;
}

export async function createExcelArchive(db, from, to) {
  if (!db || typeof db.prepare !== "function") throw new Error("D1_binding_DB_not_configured");
  const range = validateArchiveRange(from, to);
  const sports = [
    { key: "football", name: "Футбол" },
    { key: "tennis", name: "Теннис" },
    { key: "hockey", name: "Хоккей" },
  ];
  const sheets = await Promise.all(sports.map(async ({ key, name }) => {
    const result = await db.prepare(
      "SELECT start_time_utc, league, home_name, away_name, home_score, away_score, status, outcome, source, score_detail_json FROM matches WHERE sport = ? AND start_time_utc >= ? AND start_time_utc < ? ORDER BY start_time_utc ASC LIMIT ?"
    ).bind(key, range.startUtc, range.endExclusiveUtc, MAX_ROWS_PER_SPORT).all();
    return { name, rows: Array.isArray(result?.results) ? result.results : [] };
  }));
  return {
    xml: buildExcelXml(sheets),
    counts: Object.fromEntries(sheets.map(({ name, rows }) => [name, rows.length])),
    range: { from: range.from, to: range.to },
  };
}
