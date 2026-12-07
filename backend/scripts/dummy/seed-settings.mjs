// 기준값(setting)을 마이그레이션 SQL에서 읽는다 (CLAUDE.md 3번: 정책 숫자는 코드에 박지 않고 설정에서 읽는다).
// 앱은 setting 테이블에서 읽는다. 더미 생성 · 점검 스크립트는 DB 없이 돌므로 같은 값을 V1 · V2 · V11(예약 설정) SQL에서 읽는다.
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const MIGRATION = resolve(dirname(fileURLToPath(import.meta.url)), '../../src/main/resources/db/migration');
const SQL = ['V1__init.sql', 'V2__seed_base.sql', 'V11__reservation.sql'].map((f) => readFileSync(resolve(MIGRATION, f), 'utf8')).join('\n');

/** setting_key의 기본값. 없으면 오류 (값을 지어내지 않는다). */
export function seedSetting(key) {
  const m = SQL.match(new RegExp(String.raw`\('${key}',\s*'([^']*)'`));
  if (!m) throw new Error(`기본 데이터에 ${key} 설정이 없다`);
  return m[1];
}

export const seedInt = (key) => Number.parseInt(seedSetting(key), 10);

/** 털 유형별 미용 기본 간격(일) = coat_type.default_groom_weeks × 7 (POL-CYC-002, DB 설계 4-5). */
export function seedCoatGroomDays() {
  const days = {};
  const start = SQL.indexOf('INSERT INTO coat_type');
  const block = start < 0 ? '' : SQL.slice(start, SQL.indexOf(';', start));
  for (const m of block.matchAll(/\('([A-Z]+)',\s*'[^']*',\s*(\d+),\s*\d+\)/g)) {
    days[m[1]] = Number.parseInt(m[2], 10) * 7;
  }
  for (const code of ['SHORT', 'MEDIUM', 'LONG', 'CURLY']) {
    if (!days[code]) throw new Error(`기본 데이터에 털 유형 ${code}의 미용 기본 간격이 없다`);
  }
  return days;
}

/** 병원 전화번호를 문자 문구에 쓰는 모양으로 (숫자만 저장, 예: 0200000000 → 02-0000-0000). */
export function formatPhone(digits) {
  if (digits.startsWith('02')) return digits.replace(/^(02)(\d{3,4})(\d{4})$/, '$1-$2-$3');
  return digits.replace(/^(\d{3})(\d{3,4})(\d{4})$/, '$1-$2-$3');
}

/**
 * 접종 규칙(vaccine_rule) 행을 마이그레이션 순서대로 읽는다 (V2 · V4 …). 앱의 예정일 계산과 같은 값을 쓰기 위해서다.
 * INSERT … SELECT vaccine_type_id, 'PHASE', from, to, interval, count … WHERE code = 'X' 와
 * UPDATE … SET r.칸 = 값, … WHERE t.code = 'X' AND r.phase = 'P' 두 꼴만 안다. 다른 꼴이 생기면 여기를 고친다.
 * 돌려주는 값: { code: [{ phase, from, to, interval, count, complete }] } (나이 순). complete = complete_from_age_days (V6, #266)
 */
export function seedVaccineRules() {
  const files = readdirSync(MIGRATION).filter((f) => /^V\d+__.*\.sql$/.test(f))
    .sort((a, b) => Number.parseInt(a.slice(1), 10) - Number.parseInt(b.slice(1), 10));
  const rules = {};
  const num = (s) => (s.trim() === 'NULL' ? null : Number.parseInt(s, 10));
  for (const f of files) {
    const sql = readFileSync(resolve(MIGRATION, f), 'utf8').replace(/--[^\n]*/g, '');
    for (const stmt of sql.split(';')) {
      const ins = stmt.match(/INSERT INTO vaccine_rule[\s\S]*?SELECT\s+vaccine_type_id,\s*'(\w+)',\s*(\w+),\s*(\w+),\s*(\w+),\s*(\w+),[\s\S]*?WHERE code = '(\w+)'/);
      if (ins) {
        (rules[ins[6]] ??= []).push({ phase: ins[1], from: num(ins[2]), to: num(ins[3]), interval: num(ins[4]), count: num(ins[5]), complete: null });
        continue;
      }
      const upd = stmt.match(/UPDATE vaccine_rule[\s\S]*?SET\s+([\s\S]*?)\s+WHERE t\.code = '(\w+)' AND r\.phase = '(\w+)'/);
      if (upd) {
        const row = (rules[upd[2]] ?? []).find((r) => r.phase === upd[3]);
        if (!row) throw new Error(`${f}: 고칠 접종 규칙 ${upd[2]} ${upd[3]}이 없다`);
        applyRuleSet(row, upd[1], f);
      } else if (/^\s*(INSERT INTO|UPDATE|DELETE FROM) vaccine_rule/.test(stmt)) {
        throw new Error(`${f}: 읽지 못한 vaccine_rule 문장이 있다 (seedVaccineRules를 고친다)`);
      }
    }
  }
  for (const code of Object.keys(rules)) rules[code].sort((a, b) => a.from - b.from);
  return rules;
}

// UPDATE의 SET 칸 → 규칙 행 이름. note는 계산에 안 써서 넘긴다. 그 밖의 칸이 오면 멈춘다 (DB와 더미 계산이 어긋나지 않게, PR #226 리뷰)
const RULE_SET_COLUMNS = { age_from_days: 'from', age_to_days: 'to', interval_days: 'interval', dose_count: 'count', complete_from_age_days: 'complete', note: null };

/** "r.age_from_days = 112, r.note = '…'"를 규칙 행에 반영한다. 모르는 칸 · 읽지 못한 꼴이면 오류 */
export function applyRuleSet(row, setClause, where = 'SQL') {
  const parts = [];
  const re = /\s*r\.(\w+)\s*=\s*('(?:[^']|'')*'|NULL|\d+)\s*(,|$)/y;
  let m;
  while (re.lastIndex < setClause.length && (m = re.exec(setClause))) parts.push([m[1], m[2]]);
  if (!parts.length || re.lastIndex < setClause.trimEnd().length) throw new Error(`${where}: 읽지 못한 vaccine_rule UPDATE SET: ${setClause.trim().slice(0, 60)}`);
  for (const [col, val] of parts) {
    if (!(col in RULE_SET_COLUMNS)) throw new Error(`${where}: vaccine_rule UPDATE의 ${col} 칸은 읽지 못한다 (seed-settings.mjs를 고친다)`);
    const key = RULE_SET_COLUMNS[col];
    if (key) row[key] = val === 'NULL' ? null : Number.parseInt(val, 10);
  }
}

/**
 * 더미 데이터 마지막 날 (#320). 환경 변수 DUMMY_END_DATE(YYYY-MM-DD), 비우면 실행한 날의 어제(한국 시간).
 * 오늘 이후는 막는다: 미래 기록은 없다 (매뉴얼 4장). 생성 · 점검 스크립트가 같이 쓴다.
 */
export function dummyEndDate(env = process.env, now = new Date()) {
  const todayKst = new Date(now.getTime() + 9 * 3600000).toISOString().slice(0, 10);
  const yesterday = new Date(Date.parse(todayKst) - 86400000).toISOString().slice(0, 10);
  const value = (env.DUMMY_END_DATE ?? '').trim();
  if (!value) return yesterday;
  // 2026-02-30처럼 달력에 없는 날은 Date.parse가 다음 달로 넘기므로, 되돌린 날짜가 입력과 같은지도 본다
  const parsed = Date.parse(value);
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value) || Number.isNaN(parsed) || new Date(parsed).toISOString().slice(0, 10) !== value) {
    throw new Error(`DUMMY_END_DATE는 YYYY-MM-DD 형식이어야 한다: ${value}`);
  }
  if (value >= todayKst) throw new Error(`DUMMY_END_DATE는 오늘(${todayKst}, 한국 시간)보다 앞이어야 한다: ${value}`);
  return value;
}
