const SPORTS = {
  football: { slug: "soccer", pre: "40", live: "1777", draw: true },
  tennis: { slug: "tennis", pre: "83", live: "67", draw: false },
  hockey: { slug: "ice_hockey", pre: "972", live: "96", draw: false }
};
const HOUR = 3600000;
const clean = v => String(v ?? "").trim();
const name = v => clean(v).normalize("NFKD").toLowerCase().replace(/[\u0300-\u036f]/g,"").replace(/[^\p{L}\p{N}]/gu,"");

export function shouldRefreshMovi(last, now = Date.now()) {
  const ms = Date.parse(String(last ?? ""));
  return !Number.isFinite(ms) || now - ms >= HOUR;
}

export function normalizeMoviOdds(payload, sport, checkedAt) {
  const cfg = SPORTS[sport];
  if (!cfg || !Array.isArray(payload?.matches) || payload.warming === true)
    throw Error("Unexpected or warming MoviOdds response");
  return payload.matches.flatMap(m => {
    const home = clean(m?.home), away = clean(m?.away), id = clean(m?.id);
    const startTimestamp = Date.parse(m?.kickoff_utc);
    if (!id || !home || !away || name(home) === name(away) || !Number.isFinite(startTimestamp) ||
        (m.sport && m.sport !== cfg.slug) || !Array.isArray(m.quotes)) return [];
    const wanted = m.in_play === true ? cfg.live : cfg.pre;
    const stakes = {};
    let ambiguous = false;
    for (const q of m.quotes) {
      if (String(q?.group_id) !== wanted || q.suspended === true ||
          (q.fixture_id != null && String(q.fixture_id) !== id)) continue;
      if (sport === "hockey" && clean(q.line).toLowerCase() !== "to win") continue;
      const label = sport === "hockey" ? q.side : q.label;
      const normalized = name(label);
      const side = normalized === name(home) ? "w1" : normalized === name(away) ? "w2" :
        cfg.draw && ["draw","x"].includes(normalized) ? "x" : null;
      const factor = Number(q.odds_dec);
      if (!side || !Number.isFinite(factor) || factor <= 1) continue;
      const stamp = Date.parse(q.ts);
      const dateUpdateMs = Number.isFinite(stamp) ? stamp : Date.parse(checkedAt);
      if (!Number.isFinite(dateUpdateMs) || dateUpdateMs > Date.parse(checkedAt)+300000) continue;
      if (stakes[side]) { ambiguous = true; break; }
      stakes[side] = { name:{en:side,ru:{w1:"П1",w2:"П2",x:"Ничья"}[side]},factor,dateUpdateMs };
    }
    const required = cfg.draw ? ["w1","x","w2"] : ["w1","w2"];
    if (ambiguous || !required.every(k=>stakes[k])) return [];
    return [{id,startTimestamp,homeNames:[home],awayNames:[away],
      ...(sport === "hockey" ? { league: clean(m.league) } : {}),
      oddsByBookmaker:{bet365:{isBettingActive:true,markets:{
        [sport === "hockey" ? "match_winner" : "result"]:{
          name:{ru:sport === "hockey" ? "Победа в матче" : "Исход матча"},
          hasArgument:false,status:"open",stakeKeys:required,stakes
        }
      }}}}];
  });
}

async function boundedJson(response) {
  if (!response.ok) throw Error("Provider HTTP " + response.status);
  const reader = response.body.getReader(), chunks=[];
  let size=0;
  try {
    while (true) {
      const {done,value}=await reader.read();
      if(done)break;
      size+=value.byteLength;
      if(size>4*1024*1024)throw Error("MoviOdds response too large");
      chunks.push(value);
    }
  } finally { await reader.cancel().catch(()=>{}); }
  const bytes=new Uint8Array(size);
  let offset=0;
  for(const chunk of chunks){bytes.set(chunk,offset);offset+=chunk.length;}
  return JSON.parse(new TextDecoder().decode(bytes));
}

export async function refreshMoviOdds(env, scheduledTime = Date.now(), fetcher = fetch) {
  if (!env.MOVIODDS_API_KEY || !env.SPORT_DATA) return;
  const now=Number(scheduledTime), checkedAt=new Date(now).toISOString();
  const last=await env.SPORT_DATA.get("meta:movi:last-attempt-at");
  if(!shouldRefreshMovi(last,now))return;
  await env.SPORT_DATA.put("meta:movi:last-attempt-at",checkedAt,{expirationTtl:10800});
  const results=await Promise.allSettled(Object.entries(SPORTS).map(async([sport,cfg])=>{
    const params=new URLSearchParams({sport:cfg.slug,groups:cfg.pre+","+cfg.live});
    const response=await fetcher("https://moviodds.com/odds?"+params,{
      headers:{"X-API-Key":env.MOVIODDS_API_KEY.trim(),Accept:"application/json","Accept-Encoding":"gzip"},
      signal:AbortSignal.timeout(15000)
    });
    const matches=normalizeMoviOdds(await boundedJson(response),sport,checkedAt);
    await env.SPORT_DATA.put("odds:movi:"+sport,JSON.stringify({
      matches,source:"MoviOdds · bet365",updatedAt:checkedAt,message:null
    }),{expirationTtl:21600});
    return {sport,count:matches.length};
  }));
  const errors=results.filter(r=>r.status==="rejected").map(r=>{
    const status=/^Provider HTTP ([45]\d{2})$/.exec(String(r.reason?.message));
    return status ? "Provider HTTP "+status[1] : "MoviOdds data unavailable";
  });
  await env.SPORT_DATA.put("meta:movi:last-status",JSON.stringify({
    ok:errors.length===0,checkedAt,updated:results.filter(r=>r.status==="fulfilled").map(r=>r.value),errors
  }),{expirationTtl:21600});
}
