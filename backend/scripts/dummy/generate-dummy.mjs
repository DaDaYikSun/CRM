#!/usr/bin/env node
// 시연용 더미 데이터 CSV 만들기 (#147, FR-DATA-001)
// 근거: docs/planning/더미 데이터 작성 매뉴얼(2026-11-23).md 2 · 3 · 4장, DDL(2026-11-23).sql, 팀 결정 K8 · T1 · T15 · K23 · K24
//
// 실행: node backend/scripts/dummy/generate-dummy.mjs   (DUMMY_END_DATE=2026-12-10 처럼 끝 날짜를 줄 수 있다, #320)
//   → backend/src/main/resources/db/dummy/*.csv 7개를 다시 만든다 (예약은 적재하는 날부터 3주 앞날까지).
//   씨앗(SEED)과 끝 날짜가 같으면 몇 번을 돌려도 같은 파일이 나온다.
//
// 실제 사람 · 병원 정보는 넣지 않는다. 전화번호는 010-0000-0000 ~ 010-0999-9999 범위만 쓴다 (POL-DATA-001).

import { writeFileSync, mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { dummyEndDate, formatPhone, seedCoatGroomDays, seedInt, seedSetting, seedVaccineRules } from './seed-settings.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));
const OUT_DIR = resolve(HERE, '../../src/main/resources/db/dummy');

// ---------------------------------------------------------------------
// 설정
// ---------------------------------------------------------------------
// 씨앗: 매뉴얼 목표(누락률 3-4 · 결과별 전환 3-3 · 연락 700~1,300건)와 누락 아이 60~100마리를 모두 만족하는 값으로 골랐다 (PR #238 리뷰, #410에서 2026-12-01 · 12월 시연 준비에서 끝 날짜 2026-12-06 기준으로 다시 고름).
// 끝 날짜가 바뀌면 같은 씨앗이라도 데이터가 달라진다. 목표에서 벗어나면 DUMMY_SEED로 바꿔 본다 (README '시연 전 다시 넣기')
const SEED = Number(process.env.DUMMY_SEED ?? 187);
const START = '2025-06-01';           // 데이터 기간 시작 (매뉴얼 2장)
const CRM_START = seedSetting('CRM_START_DATE'); // CRM 도입일 (매뉴얼 3-4, V2 기본 데이터)
// 정책 기준값은 기본 데이터(setting)에서 읽는다 (CLAUDE.md 3번)
const MISS_THRESHOLD_DAYS = seedInt('MISS_THRESHOLD_DAYS'); // 누락 기준 (POL-MISS-001)
const RAINBOW_HOLD_DAYS = seedInt('RAINBOW_HOLD_DAYS');     // 무지개다리 같은 집 보류 (POL-TGT-003)
const END = dummyEndDate();           // 데이터 마지막 날: DUMMY_END_DATE, 비우면 실행한 날의 어제 (한국 시간, 미래 기록 없음, #320)
const OWNER_COUNT = 300;
const HOSPITAL_NAME = seedSetting('HOSPITAL_NAME');                     // V1 기본 데이터 setting (문자 문구에 씀)
const HOSPITAL_PHONE_TEXT = formatPhone(seedSetting('HOSPITAL_PHONE')); // V1 기본 데이터 setting (시연용 번호)

// 털 유형 기본 간격(일) = coat_type.default_groom_weeks × 7 (POL-CYC-002, V1 기본 데이터)
const COAT_DEFAULT_DAYS = seedCoatGroomDays();

// 접종 종류 (DB 설계 4-6 vaccine_type.code). 주요 접종: 종합백신 · 광견병 (#59)
const VACCINE_NAME = {
  DHPPL: '종합백신', CORONA: '코로나 장염', KENNEL: '켄넬코프', RABIES: '광견병',
  INFLUENZA: '인플루엔자', HEARTWORM: '심장사상충 예방약', DEWORM: '구충제',
};

// 누락 경향 (매뉴얼 3-2 · 3-4): 도입 전 30% 안팎, 도입 뒤 15~20% (아이 기준). 주기마다 확률은 아래 CYCLE_MISS. 늦었지만 14일 안 15%
const LATE_WITHIN_RATE = 0.15;
// 도입 뒤 예정일까지 안 온 아이에게 연락하는 비율 (미용은 보호자가 알아서 오는 경우가 많아 낮게)
const CONTACT_LATE_SHARE = { VACCINE: 1.0, GROOMING: 0.4 };
const CONTACT_THIS_WEEK_SHARE = 0.12; // 도입 뒤 제때 올 아이 중 예정일 전에 미리 연락한 비율 (이번 주 탭)
const REGULAR_GROOMER_MISS_FACTOR = 0.55; // 미용 꼬박꼬박 오는 아이는 접종 누락이 낮다 (가설 3)
// 심장사상충 · 구충제를 병원에서 꾸준히 받는 아이 비율과, 그 아이들의 주기마다 누락 배수 (한 달 주기라 낮게 두어야 누락이 쌓이지 않는다)
const PREVENTIVE_SHARE = 0.98;
const PREVENTIVE_MISS_BASE = 0.03;
const PREVENTIVE_LATE_BASE = 0.3; // 늦게 오는 일도 드물게: 한 달 주기라 늦은 주기가 오늘 탭을 채우지 않게
const PREVENTIVE_CONTACT_BASE = 0.7; // 예방약 주기는 많아서 늦은 아이 연락을 일부만 남긴다 (연락 건수 · 결과별 전환 목표, 매뉴얼 3-3)
// 적재하는 날(끝 날짜 다음 날 = 생성한 날) 오전에 이미 연락한 보호자 비율 (대시보드 '처리한 수', POL-MISS-009)
const TODAY_DONE_SHARE = 0.35;

// 연락 결과 비율과 전환 목표 (매뉴얼 3-3)
const RESULT_WEIGHTS = [
  ['BOOKED', 35], ['NO_ANSWER', 30], ['REFUSED', 15], ['OTHER_HOSPITAL', 10], ['WRONG_NUMBER', 10],
];
// 예약함 뒤 기준 안 방문 확률. 예정일 뒤 14일 안에 원래 올 아이(예방약 늦은 주기 등)는 이와 상관없이 전환이 되므로
// 결과 전환율이 매뉴얼 3-3(80~90%)이 되게 낮게 둔다 (#410에서 0.76 → 0.55)
const CONVERT_RATE = {
  BOOKED: 0.55, REFUSED: 0.06, OTHER_HOSPITAL: 0.03, WRONG_NUMBER: 0,
  NO_ANSWER_PHONE: 0.25, NO_ANSWER_SMS: 0.45,
};

// ---------------------------------------------------------------------
// 난수 · 날짜 도구
// ---------------------------------------------------------------------
function mulberry32(a) {
  return function () {
    a |= 0; a = (a + 0x6D2B79F5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}
const rnd = mulberry32(SEED);
const chance = (p) => rnd() < p;
const randInt = (lo, hi) => lo + Math.floor(rnd() * (hi - lo + 1));
const pick = (arr) => arr[Math.floor(rnd() * arr.length)];
function weighted(pairs) {
  const total = pairs.reduce((s, [, w]) => s + w, 0);
  let r = rnd() * total;
  for (const [v, w] of pairs) { if ((r -= w) < 0) return v; }
  return pairs[pairs.length - 1][0];
}
function shuffle(arr) {
  for (let i = arr.length - 1; i > 0; i--) { const j = Math.floor(rnd() * (i + 1)); [arr[i], arr[j]] = [arr[j], arr[i]]; }
  return arr;
}

const DAY = 86400000;
const toMs = (s) => Date.UTC(+s.slice(0, 4), +s.slice(5, 7) - 1, +s.slice(8, 10));
const fromMs = (ms) => new Date(ms).toISOString().slice(0, 10);
const addDays = (s, n) => fromMs(toMs(s) + n * DAY);
const diffDays = (a, b) => Math.round((toMs(b) - toMs(a)) / DAY); // b - a
const before = (a, b) => toMs(a) < toMs(b);
const minDate = (a, b) => (before(a, b) ? a : b);
const maxDate = (a, b) => (before(a, b) ? b : a);
const randDate = (lo, hi) => addDays(lo, randInt(0, Math.max(0, diffDays(lo, hi))));
const time = (d, h, m) => `${d} ${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:00`;
const workTime = (d) => time(d, randInt(9, 18), pick([0, 5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55]));

let uuidCounter = 0;
function uuid() { // 결정적 UUID 모양 문자열 (contact_group_id)
  uuidCounter++;
  const h = (n, len) => Math.floor(rnd() * 16 ** len).toString(16).padStart(len, '0') + '';
  return `${h(0, 8)}-${h(0, 4)}-4${h(0, 3)}-a${h(0, 3)}-${String(uuidCounter).padStart(12, '0')}`;
}

// ---------------------------------------------------------------------
// 이름 · 번호 (지어낸 값)
// ---------------------------------------------------------------------
const SURNAMES = ['김', '이', '박', '최', '정', '강', '조', '윤', '장', '임', '한', '오', '서', '신', '권', '황', '안', '송', '류', '홍'];
const GIVEN = ['민준', '서연', '지우', '하은', '도윤', '예준', '수아', '지호', '서준', '하린', '시우', '지아', '주원', '윤서', '건우',
  '채원', '우진', '다은', '현우', '수빈', '정희', '영숙', '순자', '경자', '미경', '은영', '성호', '영수', '상철', '혜진', '지훈', '유진'];
const PET_NAMES_COMMON = ['초코', '콩이', '보리'];            // 같은 이름 5마리 이상 (매뉴얼 3-1)
const PET_NAMES = ['두부', '코코', '몽이', '별이', '해피', '루이', '뭉치', '까미', '쿠키', '하루', '똘이', '사랑', '단비', '밤이',
  '호두', '망고', '모카', '라떼', '구름', '솜이', '찰떡', '복실', '봄이', '여름', '가을', '겨울', '토리', '마루', '감자', '자두',
  '체리', '레오', '맥스', '벨라', '루루', '나나', '보노', '다롱', '꼬미', '알밤', '탄이', '설이', '방울', '도치', '깜지', '흰둥'];

// 품종 (이름 · 기본 털 유형 · 체중 범위kg). 품종 선택지는 #142 시드가 정한다. 여기 이름이 시드와 같아야 적재된다
// 품종 이름은 V2__seed_base.sql의 breed 표와 같아야 한다 (#142 머지본). 점검 스크립트가 확인한다.
const BREEDS = [
  ['말티즈', 'LONG', 2, 4], ['푸들', 'CURLY', 2, 6], ['포메라니안', 'LONG', 2, 3.5], ['시츄', 'LONG', 4, 7],
  ['비숑 프리제', 'CURLY', 4, 7], ['요크셔 테리어', 'LONG', 2, 3], ['치와와', 'SHORT', 1.5, 3], ['웰시 코기', 'MEDIUM', 10, 14],
  ['골든 리트리버', 'LONG', 25, 34], ['진돗개', 'MEDIUM', 15, 23], ['시바견', 'MEDIUM', 8, 11], ['닥스훈트', 'SHORT', 5, 9],
  ['프렌치 불독', 'SHORT', 9, 13], ['비글', 'SHORT', 9, 13], ['미니어처 슈나우저', 'MEDIUM', 5, 8], ['보더 콜리', 'LONG', 14, 20],
  ['래브라도 리트리버', 'SHORT', 25, 35], ['스피츠', 'LONG', 5, 10], ['페키니즈', 'LONG', 3, 6], ['퍼그', 'SHORT', 6, 9],
  ['사모예드', 'LONG', 18, 28], ['셔틀랜드 쉽독', 'LONG', 6, 11],
];
const MIX = ['믹스', null, 3, 15];

// 010-0ABC-DEFG 꼴 11자리 (실제로 쓰지 않는 범위)
const usedPhones = new Set();
function newPhone(last4) {
  for (;;) {
    const mid = String(randInt(0, 999)).padStart(3, '0');
    const tail = last4 ?? String(randInt(0, 9999)).padStart(4, '0');
    const p = `0100${mid}${tail}`;
    if (!usedPhones.has(p)) { usedPhones.add(p); return p; }
  }
}

// ---------------------------------------------------------------------
// 직원 (staff.csv). 비밀번호는 넣지 않는다 (환경 변수, DB 설계 8장)
// ---------------------------------------------------------------------
const staff = [
  { login_id: 'demo_admin', name: '정원장', role: 'ADMIN', is_active: 1 },
  { login_id: 'demo_lead', name: '한실장', role: 'ADMIN', is_active: 1 },
  { login_id: 'demo_desk1', name: '오데스크', role: 'DESK', is_active: 1 },
  { login_id: 'demo_desk2', name: '서데스크', role: 'DESK', is_active: 1 },
  { login_id: 'demo_groomer', name: '윤미용', role: 'GROOMER', is_active: 1 },
];
const DESKS = ['demo_desk1', 'demo_desk2', 'demo_lead'];
const VET_RECORDERS = ['demo_desk1', 'demo_desk2'];
const GROOMER = 'demo_groomer';

// ---------------------------------------------------------------------
// 보호자 (owners.csv → guardian)
// ---------------------------------------------------------------------
const owners = [];
for (let i = 1; i <= OWNER_COUNT; i++) {
  const regDate = randDate('2023-06-01', addDays(END, -40));
  owners.push({
    guardian_id: i,
    name: pick(SURNAMES) + pick(GIVEN),
    phone: null,
    sub_phone: null,
    preferred_contact: weighted([['PHONE', 40], ['SMS', 45], ['', 15]]),
    phone_status: 'OK',
    phone_checked_at: regDate,
    privacy_agreed: 1,
    privacy_agreed_at: workTime(regDate),
    sms_agreed: 1,
    sms_agreed_at: workTime(regDate),
    tag_no_contact: 0, tag_sms_only: 0, tag_sensitive: 0, tag_contact_time: 0, contact_time_note: '',
    created_by_login_id: pick(DESKS),
    created_at: workTime(regDate),
    _reg: regDate,
  });
}
// 같은 뒤 4자리 3쌍 이상 (매뉴얼 3-1): 4쌍
const sharedLast4 = ['1234', '5678', '2580', '7777'];
const pairOwners = shuffle(owners.slice()).slice(0, 8);
pairOwners.forEach((o, i) => { o.phone = newPhone(sharedLast4[Math.floor(i / 2)]); });
for (const o of owners) { if (!o.phone) o.phone = newPhone(); }
for (const o of owners) { if (chance(0.25)) o.sub_phone = newPhone(); }
// 안내 문자 수신 동의 없음 약 10% (POL-DATA-003)
for (const o of shuffle(owners.slice()).slice(0, 30)) { o.sms_agreed = 0; o.sms_agreed_at = ''; if (o.preferred_contact === 'SMS') o.preferred_contact = 'PHONE'; }
// 번호 오류 10명 안팎 (FR-DASH-004)
const wrongOwners = shuffle(owners.filter((o) => o.sms_agreed === 1)).slice(0, 10);
for (const o of wrongOwners) { o.phone_status = 'WRONG'; }
// '연락 원치 않음' 7명 (POL-TGT-004)
const noContactOwners = shuffle(owners.filter((o) => o.phone_status === 'OK')).slice(0, 7);
for (const o of noContactOwners) o.tag_no_contact = 1;
// 다른 주의 태그 (FR-CUS-005)
for (const o of owners) {
  if (o.sms_agreed && !o.tag_no_contact && chance(0.05)) { o.tag_sms_only = 1; o.preferred_contact = 'SMS'; }
  if (chance(0.06)) o.tag_sensitive = 1;
  if (chance(0.05)) { o.tag_contact_time = 1; o.contact_time_note = pick(['오후 2시 이후', '오전만', '점심시간 피해서', '저녁 6시 이후']); }
}
// 번호 마지막 확인일: 일부는 1년이 넘어 배너가 뜨게 (POL-REG-008)
for (const o of owners) {
  if (before(o._reg, '2025-09-01') && chance(0.6)) o.phone_checked_at = randDate(maxDate(o._reg, '2025-01-01'), '2026-11-01');
}

// ---------------------------------------------------------------------
// 반려동물 (pets.csv → pet)
// ---------------------------------------------------------------------
const pets = [];
let petId = 0;
const nameCount = {};
function petName() {
  // 흔한 이름 3개는 각각 6~7마리가 되게 먼저 채운다
  for (const n of PET_NAMES_COMMON) { if ((nameCount[n] ?? 0) < 6 && chance(0.04)) { nameCount[n] = (nameCount[n] ?? 0) + 1; return n; } }
  const n = pick(PET_NAMES); nameCount[n] = (nameCount[n] ?? 0) + 1; return n;
}
const multiOwners = new Set(shuffle(owners.slice()).slice(0, 75).map((o) => o.guardian_id)); // 다두 가구 25%
for (const o of owners) {
  const count = multiOwners.has(o.guardian_id) ? (chance(0.25) ? 3 : 2) : 1;
  for (let k = 0; k < count; k++) {
    petId++;
    const isMix = chance(0.15);
    const [breed, coat0, wLo, wHi] = isMix ? MIX : pick(BREEDS);
    const coat = isMix ? weighted([['SHORT', 3], ['MEDIUM', 4], ['LONG', 2], ['CURLY', 1]]) : (chance(0.08) ? pick(['SHORT', 'MEDIUM', 'LONG', 'CURLY']) : coat0);
    // 나이: 어린 강아지(데이터 기간 안 출생) 약 20%, 나머지 1~15살
    const puppy = chance(0.2);
    const birth = puppy ? randDate('2025-03-01', addDays(END, -60)) : randDate('2011-01-01', '2024-04-30');
    const reg = puppy ? addDays(birth, randInt(40, 60)) : maxDate(o._reg, addDays(birth, 60));
    const estimated = !puppy && chance(0.05) ? 1 : 0; // 추정 생년월일 약 5% (POL-REG-004)
    pets.push({
      pet_id: petId,
      guardian_id: o.guardian_id,
      name: petName(),
      species: 'DOG',
      breed_name: breed,
      coat_type_code: coat,
      birth_date: estimated ? birth.slice(0, 8) + '01' : birth,
      birth_date_estimated: estimated,
      registration_no: chance(0.6) ? `D${String(petId).padStart(6, '0')}` : '',
      has_pet_insurance: weighted([['1', 15], ['0', 45], ['', 40]]),
      weight_kg: (wLo + rnd() * (wHi - wLo)).toFixed(1),
      status: 'ACTIVE',
      rainbow_at: '',
      contact_hold_until: '',
      contact_hold_by_pet_id: '',
      created_by_login_id: pick(DESKS),
      created_at: workTime(maxDate(reg, o._reg)),
      _reg: maxDate(reg, o._reg),
      _puppy: puppy,
      _owner: o,
    });
  }
}
// 같은 이름 5마리 이상인 이름 3개 이상 보장 (매뉴얼 3-1)
for (const n of PET_NAMES_COMMON) {
  const have = pets.filter((p) => p.name === n).length;
  const others = shuffle(pets.filter((p) => !PET_NAMES_COMMON.includes(p.name))).slice(0, Math.max(0, 6 - have));
  for (const p of others) p.name = n;
}

// 무지개다리 8마리, 그중 2마리는 같은 집에 다른 아이 있음 (매뉴얼 3-1, POL-END-001 · 003)
const rainbowPets = [];
const inMulti = shuffle(pets.filter((p) => multiOwners.has(p.guardian_id) && !p._puppy)).slice(0, 2);
const single = shuffle(pets.filter((p) => !multiOwners.has(p.guardian_id) && !p._puppy)).slice(0, 6);
for (const p of [...inMulti, ...single]) {
  const at = p === inMulti[0] ? addDays(END, -12) : randDate('2025-09-01', addDays(END, -45)); // 1마리는 최근이라 같은 집 보류가 아직 걸림
  p.status = 'RAINBOW';
  p.rainbow_at = time(at, randInt(10, 17), 0);
  p._rainbow = at;
  rainbowPets.push(p);
  if (multiOwners.has(p.guardian_id)) {
    const holdUntil = addDays(at, RAINBOW_HOLD_DAYS); // POL-TGT-003
    for (const s of pets.filter((x) => x.guardian_id === p.guardian_id && x !== p)) {
      (s._holds ??= []).push({ from: at, until: holdUntil }); // 생성 중에는 보류 기간을 늘 기억한다
      if (!before(holdUntil, END)) { s.contact_hold_until = holdUntil; s.contact_hold_by_pet_id = p.pet_id; } // CSV에는 END에 아직 걸린 보류만
    }
  }
}

// ---------------------------------------------------------------------
// 미용 패턴 (매뉴얼 3-2): 일정 40%, 들쭉날쭉 20%, 0~1회 15%, 보통 25%
// ---------------------------------------------------------------------
for (const p of pets) {
  const groomer = p.coat_type_code === 'LONG' || p.coat_type_code === 'CURLY' ? chance(0.85) : chance(0.35);
  p._groom = groomer ? weighted([['REGULAR', 40], ['JUMPY', 20], ['FEW', 15], ['NORMAL', 25]]) : null;
}

// ---------------------------------------------------------------------
// 방문 · 연락 만들기
// ---------------------------------------------------------------------
const vaccinations = [];
const groomings = [];
const contacts = [];

const alive = (p, d) => !p._rainbow || before(d, p._rainbow);
const inData = (d) => !before(d, START) && !before(END, d);
const canContact = (o) => !o.tag_no_contact;
/** 같은 집 아이가 무지개다리를 건넌 날부터 보류 끝날(포함)까지는 연락하지 않는다 (POL-TGT-003, RAINBOW_HOLD_DAYS) */
const onHold = (p, d) => (p._holds ?? []).some((h) => !before(d, h.from) && !before(h.until, d));

function addVaccination(p, code, d) {
  vaccinations.push({
    pet_id: p.pet_id, vaccine_type_code: code, visit_date: d,
    memo: chance(0.08) ? pick(['기침 조금 있음', '접종 후 30분 관찰', '체중 늘었음', '다음엔 오후 방문 희망']) : '',
    brought_by_phone: p._owner.sub_phone && chance(0.15) ? p._owner.sub_phone : '',
    created_by_login_id: pick(VET_RECORDERS),
    created_at: workTime(d),
  });
}
function addGrooming(p, d) {
  groomings.push({
    pet_id: p.pet_id, visit_date: d,
    memo: chance(0.15) ? pick(['발톱 짧게', '얼굴 둥글게', '귀 털 정리', '예민해서 천천히', '목욕만']) : '',
    brought_by_phone: p._owner.sub_phone && chance(0.15) ? p._owner.sub_phone : '',
    created_by_login_id: GROOMER,
    created_at: workTime(d),
  });
}

function smsBody(service, p, due, code) {
  if (service === 'VACCINE') {
    return `[${HOSPITAL_NAME}] ${p.name}의 ${VACCINE_NAME[code]} 접종 예정일은 ${due}입니다. 방문 전 ${HOSPITAL_PHONE_TEXT}로 예약해 주세요.`;
  }
  return `[${HOSPITAL_NAME}] ${p.name}의 다음 미용 예정일은 ${due} 무렵입니다. 원하시는 날짜를 ${HOSPITAL_PHONE_TEXT}로 알려 주세요.`;
}

/**
 * 연락 한 번 (묶음). 결과를 정하고 기록을 남긴다. 전환 여부(재방문 확률)를 돌려준다.
 * 전환 여부 자체(is_converted)는 CSV에 넣지 않는다. 적재 뒤 #154 규칙(DB 설계 5-3)으로 채운다.
 */
// 마지막 연락 결과 (2일차까지 본 결과). 거절 · 다른 병원 · 번호 오류면 연락이 재방문으로 이어지지 않을 때 오지 않는다
let lastContactResult = null;
const NOT_COMING = ['REFUSED', 'OTHER_HOSPITAL', 'WRONG_NUMBER'];
/** 연락 방법과 결과 (매뉴얼 3-3). 문자만 보내고 답이 없으면 결과 null */
function methodAndResult(o) {
  if (o.phone_status === 'WRONG') return { method: 'PHONE', result: 'WRONG_NUMBER' };
  if (o.tag_sms_only) return { method: 'SMS', result: null };
  const method = o.preferred_contact === 'SMS' && o.sms_agreed ? (chance(0.7) ? 'SMS' : 'PHONE') : 'PHONE';
  const result = method === 'PHONE' ? weighted(RESULT_WEIGHTS.filter(([r]) => r !== 'WRONG_NUMBER')) : (chance(0.4) ? 'BOOKED' : null);
  return { method, result };
}
function contactFor(p, service, code, due, day) {
  lastContactResult = null;
  const o = p._owner;
  const items = [{ p, code }];
  const groupId = uuid();
  const desk = pick(DESKS);
  const { method, result } = methodAndResult(o);
  const rows = (m, r, d, note) => {
    for (const it of items) {
      cycleContacts.push(contacts.length);
      contacts.push({
        contact_group_id: groupId,
        guardian_id: o.guardian_id,
        pet_id: it.p.pet_id,
        service_type: service,
        vaccine_type_code: it.code ?? '',
        method: m,
        result: r ?? '',
        is_mock_sms: m === 'SMS' ? 1 : 0,
        sms_template: m === 'SMS' ? service : '',
        sms_body: m === 'SMS' ? smsBody(service, it.p, due, it.code) : '',
        talked_with: m === 'PHONE' && r && r !== 'NO_ANSWER' && r !== 'WRONG_NUMBER' ? (chance(0.85) ? 'SELF' : 'FAMILY') : '',
        memo: note ?? '',
        next_contact_date: r === 'NO_ANSWER' ? addDays(d, 1) : '',
        contacted_at: workTime(d),
        created_by_login_id: desk,
      });
    }
  };
  if (method === 'PHONE' && result === 'NO_ANSWER') {
    rows('PHONE', 'NO_ANSWER', day);
    // 다음 날 2일차 (POL-TGT-006, 매뉴얼 3-3: 2일차까지만)
    const d2 = addDays(day, 1);
    lastContactResult = 'NO_ANSWER';
    if (before(END, d2) || onHold(p, d2)) return 0;
    // 2일차도 전화한다. 또 안 받으면 주기 연락을 마치고 수신 동의가 있으면 모의 발송 문자 (POL-TGT-006, C14).
    // 그 문자 행은 적재 때 후속 처리(C14)가 더한다. 여기서는 만들지 않는다
    const follow = 'PHONE';
    const groupId2 = uuid();
    const r2 = chance(0.6) ? 'NO_ANSWER' : 'BOOKED';
    for (const it of items) {
      cycleContacts.push(contacts.length);
      contacts.push({
        contact_group_id: groupId2, guardian_id: o.guardian_id, pet_id: it.p.pet_id, service_type: service,
        vaccine_type_code: it.code ?? '', method: follow, result: r2, is_mock_sms: 0,
        sms_template: '', sms_body: '',
        talked_with: r2 === 'BOOKED' ? 'SELF' : '', memo: '2일차', next_contact_date: '',
        contacted_at: workTime(d2), created_by_login_id: desk,
      });
    }
    lastContactResult = r2;
    if (r2 === 'BOOKED') return CONVERT_RATE.BOOKED;
    return o.sms_agreed ? CONVERT_RATE.NO_ANSWER_SMS : CONVERT_RATE.NO_ANSWER_PHONE; // 마침 문자가 나가면 문자 전환율
  }
  rows(method, result, day, result === 'REFUSED' ? pick(['다음에 연락 달라고 함', '당분간 안 온다고 함', '']) : '');
  lastContactResult = result;
  if (result === null) return CONVERT_RATE.NO_ANSWER_SMS; // 문자만 보내고 답 없음
  return CONVERT_RATE[result];
}

// ---------------------------------------------------------------------
// 예정일 계산: 백엔드 cycle과 같은 규칙 (DB 설계 4-7 · 5-1, K24, PR #202)
// 적재기는 방문을 시간 순서로 넣으며 cycle을 부른다. 여기서도 같은 규칙으로 예정일을 내야
// 생성 때 의도한 '제때 · 늦음 · 누락'이 적재 뒤 저장된 missed_at과 같아진다.
// ---------------------------------------------------------------------
const VACCINE_RULES = seedVaccineRules(); // 마이그레이션(V2 · V4 …)의 vaccine_rule 행
const MAJOR = ['DHPPL', 'RABIES']; // 주요 접종 (#59, 누락률에 넣음)

/** VaccineDueDateCalculator.nextDueDate + SchedulePlanner.nextVaccineDue (기록 없으면 등록일보다 이르지 않게, 기초 끝 나이 #266) */
function nextVaccineDue(p, code, doses) {
  const rules = VACCINE_RULES[code];
  if (!rules) return null;
  if (!doses.length) return maxDate(addDays(p.birth_date, rules[0].from), p._reg);
  const last = doses[doses.length - 1];
  const age = diffDays(p.birth_date, last);
  let remaining = doses.length;
  for (let i = 0; i < rules.length; i++) {
    const row = rules[i];
    if (row.count === null) continue;
    // 이 행을 채우는 중 기초 끝 나이(complete_from_age_days) 이후 기록이 있으면 다 채운 것으로 본다 (종합백신 16주, #266)
    const filled = remaining === row.count || (remaining < row.count && row.complete !== null && age >= row.complete);
    if (remaining < row.count && !filled) return addDays(last, row.interval);
    if (filled) {
      const nextCounted = rules.slice(i + 1).find((r) => r.count !== null);
      if (nextCounted) return addDays(last, nextCounted.interval);
      if (i + 1 < rules.length) return addDays(last, rules[i + 1].interval);
      break;
    }
    remaining -= row.count;
  }
  const repeating = rules.filter((r) => r.count === null);
  if (!repeating.length) return null;
  let chosen = repeating[0];
  for (const r of repeating) {
    if (r.from <= age && (r.to === null || age < r.to)) return addDays(last, r.interval);
    if (r.from <= age) chosen = r;
  }
  return addDays(last, chosen.interval);
}

/**
 * GroomIntervalCalculator + SchedulePlanner.nextGroom: 최근 5건 간격 중 기본 간격 2배 이하의 중앙값, 2회 미만이면 기본 간격.
 * 미용 기록이 없으면 예정 없음 (POL-CYC-002, #338)
 */
function nextGroomDue(p, dates) {
  const def = COAT_DEFAULT_DAYS[p.coat_type_code];
  const uniq = [...new Set(dates)].sort();
  if (!uniq.length) return null;
  let days = def;
  if (uniq.length >= 2) {
    const recent = uniq.slice(-5);
    const gaps = [];
    for (let i = 1; i < recent.length; i++) { const g = diffDays(recent[i - 1], recent[i]); if (g <= def * 2) gaps.push(g); }
    if (gaps.length) {
      gaps.sort((a, b) => a - b);
      const n = gaps.length;
      days = n % 2 ? gaps[(n - 1) / 2] : Math.floor((gaps[n / 2 - 1] + gaps[n / 2] + 1) / 2);
    }
  }
  return addDays(uniq[uniq.length - 1], days);
}

// 주기마다 누락 확률. 지표는 아이 기준(기간 안 주기 중 하나라도 누락이면 누락, T15)이라
// 주기 하나의 확률은 매뉴얼 목표(도입 전 30% 안팎 · 도입 뒤 15~20%)보다 낮게 둔다. 맞춘 값은 끝에 출력한다.
const CYCLE_MISS = {
  VACCINE: { before: 0.17, after: 0.17 },
  GROOMING: { before: 0.12, after: 0.04 },
};
const JUDGE_DAY = addDays(END, 1); // 적재 뒤 판정 작업이 도는 날 (END 다음 날로 본다)
const BASELINE_FROM = '2024-07-01'; // 등록 뒤 기록은 이날부터 (기간 직전 기준 접종)
const GROOM_CAP = 10; // 매뉴얼 2장: 미용 오는 아이마다 3~10회
let cycleContacts = []; // 지금 주기에서 만든 연락 행 (전환 기대값 계산용)
const cycles = []; // { p, service, code, due, visit } 생성 때 기대 누락률을 세는 데 쓴다
const openAfter = []; // 끝 날짜 뒤 예정의 열린 주기 (cycles에는 없다)

/** 연락 결과로 이번 주기에 기준 안에 오지 않음: 한참 늦게 오거나 안 옴 */
// comesBack: 예방약처럼 다음 달에도 오는 아이는 이번 주기만 늦게(기준 밖) 온다
const notComing = (due, comesBack = false) => (comesBack || chance(0.5) ? addDays(due, randInt(MISS_THRESHOLD_DAYS + 1, 60)) : null);

/**
 * 예정 하나(due)에 대한 실제 방문일을 정한다. 안 오면 null.
 * 도입 뒤 예정은 제때 안 왔으면 연락하고, 연락 결과에 따라 기준(14일) 안에 오게 한다.
 */
// opts: missBase · lateBase · contactBase(누락 · 늦음 · 연락 확률 배수), comesBack(연락 결과로 안 와도 다음 주기엔 옴). simulate opts를 그대로 받는다
function outcome(p, service, code, due, { missBase = 1, lateBase = 1, contactBase = 1, comesBack = false } = {}) {
  const after = !before(due, CRM_START);
  let missRate = CYCLE_MISS[service][after ? 'after' : 'before'] * missBase;
  if (p._groom === 'REGULAR' && service === 'VACCINE') missRate *= REGULAR_GROOMER_MISS_FACTOR;
  const r = rnd();
  let visit;
  if (r < missRate) visit = chance(0.55) ? addDays(due, randInt(MISS_THRESHOLD_DAYS + 1, 90)) : null; // 누락 (늦게 오거나 안 옴)
  else if (r < missRate + LATE_WITHIN_RATE * lateBase) visit = addDays(due, randInt(1, MISS_THRESHOLD_DAYS)); // 늦었지만 기준 안
  else visit = addDays(due, randInt(-3, 0)); // 제때

  // 도입 뒤: 예정일까지 안 왔으면 데스크가 연락 (오늘 탭)
  const notYet = visit === null || before(due, visit);
  if (after && notYet && canContact(p._owner) && inData(due) && before(due, END) && chance(CONTACT_LATE_SHARE[service] * contactBase)) {
    const day = addDays(due, randInt(0, 2));
    // 연락은 그 주기의 방문보다 앞서야 한다. 방문 뒤 연락은 다음 주기에 붙으므로 만들지 않는다 (PR #226 CodeRabbit)
    if (!before(END, day) && !onHold(p, day) && (visit === null || before(day, visit))) {
      const conv = contactFor(p, service, code, due, day);
      // 연락이 재방문으로 이어지면 기준 안에 온다. 이어지지 않으면 원래 정해진 대로, 다만 거절 · 다른 병원 · 번호 오류면 기준 안에 오지 않는다
      // (전환 판정 #154는 연락 뒤 기준 안 방문을 전환으로 세므로, 결과별 전환율이 매뉴얼 3-3과 맞게)
      if (chance(conv)) visit = addDays(day, randInt(1, Math.max(1, Math.min(12, diffDays(day, addDays(due, MISS_THRESHOLD_DAYS))))));
      else if (NOT_COMING.includes(lastContactResult)) visit = notComing(due, comesBack);
    }
  } else if (after && !notYet && canContact(p._owner) && inData(due) && chance(CONTACT_THIS_WEEK_SHARE * contactBase)) {
    // 도입 뒤: 이번 주 탭 — 예정일 전에 미리 연락 (예정일까지 아직 안 온 아이)
    const day = addDays(due, -randInt(1, 5));
    if (inData(day) && before(day, visit) && !onHold(p, day)) {
      const conv = contactFor(p, service, code, due, day); // 제때 올 아이라 방문은 그대로, 거절 · 다른 병원 · 번호 오류만 안 옴
      if (NOT_COMING.includes(lastContactResult) && !chance(conv)) visit = notComing(due, comesBack);
    }
  } else if (!after && notYet && canContact(p._owner) && chance(0.03) && inData(due)) {
    const day = addDays(due, randInt(0, 3));
    if (!onHold(p, day)) contactFor(p, service, code, due, day); // 도입 전: 연락 기록이 거의 없음
  }
  if (visit && (before(END, visit) || !alive(p, visit))) return null;
  return visit;
}

/**
 * 한 아이 · 서비스(· 접종 종류)의 주기를 등록일부터 데이터 끝까지 이어 간다. 적재기가 cycle로 만들 주기와 같다.
 * history: 등록 전 과거 기록 (이미 넣은 방문일, 오름차순)
 * opts.missBase: 누락 확률 배수, opts.stop(n): 방문 n번째 뒤 그만 오는지 (미용 0~1회 아이)
 * opts.firstVisit: 미용 첫 방문일. 미용은 기록이 생겨야 예정이 생기므로 첫 방문은 주기 없이 넣는다 (POL-CYC-002, #338)
 */
function simulate(p, service, code, history, opts = {}) {
  const dates = [...history];
  const nextDue = () => (service === 'GROOMING' ? nextGroomDue(p, dates) : nextVaccineDue(p, code, dates));
  const record = (d) => {
    if (service === 'VACCINE') addVaccination(p, code, d); else addGrooming(p, d);
    dates.push(d);
    // 그 주기의 방문 시각 (적재기는 방문일 + 입력 시각으로 줄을 세운다, DummyTimeline.visit)
    const last = cycles[cycles.length - 1];
    if (last && last.p === p && last.visit === d) last.visitAt = `${d} ${(service === 'VACCINE' ? vaccinations : groomings).at(-1).created_at.slice(11)}`;
  };
  let visits = 0;
  if (opts.firstVisit) {
    if (before(END, opts.firstVisit) || !alive(p, opts.firstVisit)) return;
    record(opts.firstVisit);
    visits++;
  }
  let due = nextDue();
  let guard = 0;
  while (due && !before(END, due) && guard++ < 400) {
    if (!alive(p, due)) break;
    if (opts.stop?.(visits)) { cycles.push({ p, service, code, due, visit: null, contacts: cycleContacts.splice(0) }); break; }
    // 기록 시작일(floor) 전에 예정이 된 주기는 기록을 두지 않고, 시작일 무렵 늦게 온 것으로 닫는다 (그 전 기간의 누락)
    const floor = opts.floor ?? BASELINE_FROM;
    if (before(due, floor)) {
      const v = randDate(floor, minDate(addDays(floor, 30), END));
      if (!alive(p, v)) { cycles.push({ p, service, code, due, visit: null, contacts: cycleContacts.splice(0) }); break; } // 무지개다리 뒤 방문은 없다
      cycles.push({ p, service, code, due, visit: v, contacts: cycleContacts.splice(0) });
      record(v);
      visits++;
      due = nextDue();
      continue;
    }
    cycleContacts = [];
    let v = opts.forceLate?.(visits, due) ? addDays(due, randInt(MISS_THRESHOLD_DAYS + 20, MISS_THRESHOLD_DAYS + 60)) : outcome(p, service, code, due, opts);
    if (v && (before(END, v) || !alive(p, v))) v = null;
    // 제때(예정일 며칠 전) 방문이 기록 시작일 · 등록일 앞으로 가지 않게. 등록일 전 방문은 적재기가 등록 전 과거 기록으로 넣어 주기가 어긋난다
    const lower = maxDate(floor, p._reg);
    if (v && before(v, lower)) v = lower;
    if (v === null) {
      // 안 옴: 주기는 열린 채 판정된다. 한참 뒤 늦게라도 오는 아이도 있다
      const late = addDays(due, randInt(60, 200));
      if (!before(END, late) && alive(p, late) && chance(0.35)) {
        cycles.push({ p, service, code, due, visit: late, contacts: cycleContacts.splice(0) });
        record(late);
        visits++;
        due = nextDue();
        continue;
      }
      cycles.push({ p, service, code, due, visit: null, contacts: cycleContacts.splice(0) });
      break;
    }
    cycles.push({ p, service, code, due, visit: v, contacts: cycleContacts.splice(0) });
    record(v);
    visits++;
    due = nextDue();
  }
  // 끝 날짜 뒤가 예정일인 열린 주기 (적재하는 날의 오늘 · 이번 주 탭에 나올 수 있다)
  if (due && before(END, due)) openAfter.push({ p, service, code, due, visit: null, contacts: [] });
}

/** 등록 전 과거 기록 (등록할 때 이전 병원 · 수첩에서 옮겨 적은 접종). 계산이 기초접종을 다 채운 것으로 보게 한다 (K24) */
function priorVaccines(p) {
  const reg = p._reg;
  const out = { DHPPL: [], RABIES: [] };
  const addIf = (code, d) => { if (before(d, reg) && !before(d, p.birth_date)) out[code].push(d); };
  // 종합백신 기초 5회 (6차 접종표 1~5차), 1살 넘었으면 등록 전 1년 안 추가접종 1회
  for (let k = 0; k < 5; k++) addIf('DHPPL', addDays(p.birth_date, 42 + 14 * k + randInt(0, 3)));
  if (out.DHPPL.length === 5 && diffDays(p.birth_date, reg) > 365 + 98) {
    addIf('DHPPL', randDate(maxDate(addDays(reg, -330), addDays(p.birth_date, 365)), addDays(reg, -15)));
  }
  // 광견병 1회 (등록 전 1년 안)
  if (diffDays(p.birth_date, reg) > 112 + 15) {
    addIf('RABIES', randDate(maxDate(addDays(reg, -330), addDays(p.birth_date, 112)), addDays(reg, -15)));
  }
  return out;
}

for (const p of pets) {
  const birth = p.birth_date;

  // 주요 접종 (종합백신 · 광견병): 모든 아이. 등록 전 과거 기록을 먼저 두고 등록일부터 주기를 돈다
  const prior = priorVaccines(p);
  for (const code of MAJOR) {
    for (const d of prior[code]) addVaccination(p, code, d);
    simulate(p, 'VACCINE', code, prior[code]);
  }

  // 심장사상충 · 구충제: 규칙이 있어 모든 아이에게 예정이 생긴다. 대부분 아이(PREVENTIVE_SHARE)는 병원에서 꾸준히 받아
  // 주기대로 오고(한 달 · 석 달 주기라 주기마다 누락 확률은 낮게), 나머지는 첫 예정부터 오지 않는다 (열린 주기가 판정됨,
  // 주요 접종이 아니라 누락률에는 안 들어가지만 누락 탭 · 카드에는 나온다)
  const usesPreventive = chance(PREVENTIVE_SHARE);
  for (const code of ['HEARTWORM', 'DEWORM']) {
    simulate(p, 'VACCINE', code, [], usesPreventive ? { missBase: PREVENTIVE_MISS_BASE, lateBase: PREVENTIVE_LATE_BASE, contactBase: PREVENTIVE_CONTACT_BASE, comesBack: true, floor: START } : { stop: () => true });
  }

  // 선택 접종 (코로나 장염 · 켄넬코프 · 인플루엔자): 규칙 행은 V5(#207). 그 종류 기록이 있는 아이만 예정이 생긴다 (#204).
  // 첫 기록은 접종 규칙 표 1-1 · 3장 값(시작 나이, 2회 14일 간격)으로 두고, 그 뒤 추가접종은 주요 접종처럼 주기대로 온다
  // (기초 2회를 다 맞아야 다음 예정이 1년 뒤라 어른 아이도 2회를 둔다)
  for (const [code, startAge] of [['CORONA', 42], ['KENNEL', 70], ['INFLUENZA', 98]]) {
    if (!chance(p._puppy ? 0.5 : 0.15)) continue;
    let d = p._puppy ? addDays(birth, startAge + randInt(0, 3)) : randDate(maxDate(BASELINE_FROM, p._reg), addDays(END, -30));
    const doses = [];
    for (let k = 0; k < 2 && !before(END, d) && alive(p, d); k++) {
      if (!before(d, BASELINE_FROM)) { addVaccination(p, code, d); doses.push(d); }
      d = addDays(d, 14 + randInt(0, 3));
    }
    if (doses.length) simulate(p, 'VACCINE', code, doses);
  }

  // 미용: 미용 기록이 있는 아이만 예정이 생긴다 (POL-CYC-002, #338). 첫 방문은 예정 없이 오고, 그 뒤부터 주기를 돈다.
  // 미용 안 오는 아이는 미용 예정이 없다
  if (!p._groom) continue;
  const groomFrom = maxDate(BASELINE_FROM, p._reg);
  if (p._groom === 'FEW') { // 기록 0~1회: 1회면 첫 방문 뒤 다음 예정에 오지 않는다
    if (chance(0.5)) simulate(p, 'GROOMING', null, [], { firstVisit: randDate(groomFrom, END), stop: () => true });
    continue;
  }
  const bigGapAt = p._groom === 'JUMPY' ? randInt(1, 4) : -1; // 한 번 크게 늦음 (다른 곳에서 미용, 매뉴얼 3-2)
  // 미용 기록이 10회를 넘지 않게 미용을 다니기 시작한 날(첫 방문)을 정한다
  const def = COAT_DEFAULT_DAYS[p.coat_type_code];
  const floor = maxDate(groomFrom, addDays(END, -def * 8));
  simulate(p, 'GROOMING', null, [], {
    firstVisit: randDate(floor, minDate(addDays(floor, 30), END)),
    floor,
    missBase: p._groom === 'REGULAR' ? 0.4 : 1.0,
    // 크게 늦는 일(다른 곳에서 미용)은 도입 전 주기에만: 도입 뒤에는 병원이 예정일에 연락한다 (매뉴얼 3-4)
    forceLate: (n, due) => n === bigGapAt && before(due, CRM_START),
  });
}

// 다두 가구 묶음 연락 (매뉴얼 3-1 · 3-3, FR-TGT-002, 가설 2): 도입 뒤 미용 전화 예약(BOOKED) 한 번에
// 같은 집 다른 아이도 함께 묶는다. 묶음 행은 같은 contact_group_id · 보호자 · 연락 시각 · 방법 · 결과를 쓴다.
// 묶는 아이는 그 연락 뒤 기준(MISS_THRESHOLD_DAYS) 안에 이미 미용을 받은 아이만 고른다 (방문을 새로 만들지 않아 주기 계산이 그대로).
// 그 연락 전에 미용 기록이 있어야 열린 미용 예정이 있어 연락이 붙는다 (POL-CYC-002, #338. 없으면 적재기가 뺀다)
const GROUP_CONTACT_SHARE = 0.6;
const siblingContacts = []; // 묶음으로 더한 아이 행 (기대 전환율 계산용)
for (const o of owners.filter((x) => multiOwners.has(x.guardian_id) && canContact(x))) {
  const kids = pets.filter((p) => p.guardian_id === o.guardian_id);
  const booked = contacts.filter((c) => c.guardian_id === o.guardian_id && c.service_type === 'GROOMING' && c.method === 'PHONE'
    && c.result === 'BOOKED' && !before(c.contacted_at.slice(0, 10), CRM_START));
  if (!booked.length || !chance(GROUP_CONTACT_SHARE)) continue;
  const c = pick(booked);
  const day = c.contacted_at.slice(0, 10);
  const b = kids.find((k) => k.pet_id !== c.pet_id && alive(k, day) && !onHold(k, day)
    && groomings.some((g) => g.pet_id === k.pet_id && before(g.visit_date, day))
    && groomings.some((g) => g.pet_id === k.pet_id && before(day, g.visit_date) && !before(addDays(day, MISS_THRESHOLD_DAYS), g.visit_date))
    && !contacts.some((x) => x.contact_group_id === c.contact_group_id && x.pet_id === k.pet_id));
  if (!b) continue;
  siblingContacts.push(contacts.length);
  contacts.push({ ...c, pet_id: b.pet_id });
}

// 적재하는 날 오전에 이미 한 연락 (대시보드 '오늘 할 일' 처리한 수, POL-MISS-009 · POL-TGT-010).
// 끝 날짜 다음 날이 생성한 날(한국 시간)일 때만 넣는다. 그날 09:00~10:55 중 생성한 시각보다 이른 연락만 둔다 (미래 기록 없음, #320).
// 그날 오늘 · 이번 주 탭에 나올 주기(누락 판정 전, 예정일이 이번 주 일요일까지, 이번 주기에 연락이 없던 것)가 있는 보호자 중
// TODAY_DONE_SHARE만큼을 골라 보호자마다 한 번(한 묶음)에 그 보호자의 대상 항목을 모두 연락한다 (같은 보호자 같은 날 거듭 연락 없음, POL-CNT-006).
// 전화 안 받음의 2일차는 다음 날이라 넣지 않는다 (POL-TGT-006)
const LOAD_DAY = addDays(END, 1);
const NOW_KST = new Date(Date.now() + 9 * 3600000).toISOString().slice(0, 19).replace('T', ' ');
const todayContacts = []; // contacts 번호 (기대 전환율 계산용)
const todayStat = { owners: 0, pets: new Set(), candidates: new Set(), todayTab: new Set(), todayDone: new Set(), dropped: 0 };
if (LOAD_DAY === NOW_KST.slice(0, 10)) {
  const weekEnd = addDays(LOAD_DAY, (7 - new Date(toMs(LOAD_DAY)).getUTCDay()) % 7); // 이번 주 일요일 (월~일, POL-TGT-001)
  const byOwner = new Map();
  for (const c of [...cycles.filter((x) => x.visit === null), ...openAfter]) {
    const { p } = c;
    if (c.contacts.length || p.status === 'RAINBOW' || !canContact(p._owner) || onHold(p, LOAD_DAY)) continue;
    if (before(addDays(c.due, MISS_THRESHOLD_DAYS), LOAD_DAY) || before(weekEnd, c.due)) continue; // 누락 판정됨 · 다음 주 예정
    todayStat.candidates.add(p.pet_id);
    if (!before(LOAD_DAY, c.due)) todayStat.todayTab.add(p.pet_id);
    if (!byOwner.has(p._owner)) byOwner.set(p._owner, []);
    byOwner.get(p._owner).push(c);
  }
  for (const [o, items] of byOwner) {
    if (!chance(TODAY_DONE_SHARE)) continue;
    const groupId = uuid();
    const desk = pick(DESKS);
    const { method, result } = methodAndResult(o);
    const at = time(LOAD_DAY, randInt(9, 10), pick([0, 5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55]));
    const talked = method === 'PHONE' && result && result !== 'NO_ANSWER' && result !== 'WRONG_NUMBER' ? (chance(0.85) ? 'SELF' : 'FAMILY') : '';
    if (at >= NOW_KST) { todayStat.dropped++; continue; } // 생성한 시각 뒤 연락은 미래 기록이다
    const sms = items.find((c) => c.service === 'VACCINE') ?? items[0]; // 접종 · 미용이 섞이면 접종 문구 (T4)
    for (const c of items) {
      todayContacts.push(contacts.length);
      todayStat.pets.add(c.p.pet_id);
      if (!before(LOAD_DAY, c.due)) todayStat.todayDone.add(c.p.pet_id);
      contacts.push({
        contact_group_id: groupId, guardian_id: o.guardian_id, pet_id: c.p.pet_id, service_type: c.service,
        vaccine_type_code: c.code ?? '', method, result: result ?? '', is_mock_sms: method === 'SMS' ? 1 : 0,
        sms_template: method === 'SMS' ? sms.service : '', sms_body: method === 'SMS' ? smsBody(sms.service, sms.p, sms.due, sms.code) : '',
        talked_with: talked, memo: '', next_contact_date: result === 'NO_ANSWER' ? addDays(LOAD_DAY, 1) : '',
        contacted_at: at, created_by_login_id: desk,
      });
    }
    todayStat.owners++;
  }
}

// 기대 누락률 (POL-MISS-003 · 004, T15): 서비스별, 기간 안에 예정일이 된 주기 중 결과가 정해진 것만, 아이 기준.
// 적재 뒤 SQL 집계와 대조한다 (#157). 무지개다리 아이 · 주요 접종이 아닌 접종은 뺀다
function expectedMissRate(service, from, to, only = () => true) {
  const byPet = new Map();
  for (const c of cycles) {
    if (c.service !== service || c.p.status === 'RAINBOW' || !only(c.p)) continue;
    if (service === 'VACCINE' && !MAJOR.includes(c.code)) continue;
    if (before(c.due, from) || before(to, c.due)) continue;
    const missed = c.visit ? before(addDays(c.due, MISS_THRESHOLD_DAYS), c.visit) : before(addDays(c.due, MISS_THRESHOLD_DAYS), JUDGE_DAY);
    const decided = c.visit !== null || missed;
    if (!decided) continue;
    byPet.set(c.p.pet_id, (byPet.get(c.p.pet_id) ?? false) || missed);
  }
  const n = byPet.size;
  const m = [...byPet.values()].filter(Boolean).length;
  return { n, m, rate: n ? Math.round((1000 * m) / n) / 10 : 0 };
}
const lastBefore = addDays(CRM_START, -1);
for (const service of ['VACCINE', 'GROOMING']) {
  const pre = expectedMissRate(service, START, lastBefore);
  const post = expectedMissRate(service, CRM_START, END);
  console.log(`기대 누락률 ${service}: 도입 전 ${pre.rate}% (${pre.m}/${pre.n}), 도입 뒤 ${post.rate}% (${post.m}/${post.n})`);
}
// 기대 전환율 (#154 ConversionRule: 기준 안 방문이면 방문 시각 전 마지막 연락이 전환). 도입 뒤 연락만, 결과별.
// 적재기와 같은 기준으로 연락을 주기에 붙인다: 등록일 전 연락은 넣지 않고, 연락한 시각에 열려 있던 주기(그 시각 뒤에 방문한 첫 주기)에 붙인다.
// 2일차 전화도 안 받으면 후속 처리(C14)가 같은 시각에 모의 발송 문자 행을 더하므로 그 행도 넣는다 (PR #238 리뷰)
{
  const regOf = new Map(pets.map((p) => [p.pet_id, p._reg]));
  const petStatus = new Map(pets.map((p) => [p.pet_id, p.status]));
  const streams = new Map();
  const openAfterEnd = new Map(); // 아이 · 서비스 · 종류별 '데이터 끝 뒤 예정' 주기의 연락 (주기마다 상태가 따로다)
  for (const c of cycles) {
    const k = `${c.p.pet_id}|${c.service}|${c.code}`;
    if (!streams.has(k)) streams.set(k, []);
    streams.get(k).push(c);
    c.rows = [];
  }
  const place = (list, from, x) => {
    let i = from;
    while (i < list.length && list[i].visitAt && x.contacted_at >= list[i].visitAt) i++;
    if (i < list.length) list[i].rows.push(x);
    else { // 데이터 끝 뒤 예정의 열린 주기에 붙는다 (방문 없음, 전환 아님)
      const k = `${x.pet_id}|${list[0].service}|${list[0].code}`;
      if (!openAfterEnd.has(k)) openAfterEnd.set(k, []);
      openAfterEnd.get(k).push(x);
    }
  };
  const inData = (x) => !before(x.contacted_at.slice(0, 10), regOf.get(x.pet_id));
  for (const list of streams.values()) {
    list.forEach((c, i) => (c.contacts ?? []).forEach((idx) => { if (inData(contacts[idx])) place(list, i, contacts[idx]); }));
  }
  for (const idx of siblingContacts) { // 같은 집 묶음 연락으로 더한 아이 행
    const x = contacts[idx];
    const list = streams.get(`${x.pet_id}|GROOMING|null`);
    if (list && inData(x)) place(list, 0, x);
  }
  const stat = {};
  const out = [];
  const afterEnd = [...openAfterEnd.values()].map((rows) => ({ rows, visit: null, visitAt: null, due: END }));
  const loadDay = todayContacts.map((i) => ({ rows: [contacts[i]], visit: null, visitAt: null, due: END })); // 적재하는 날 연락: 아직 방문 없음
  for (const c of [...cycles, ...afterEnd, ...loadDay]) {
    // 적재기가 넣는 순서 (DummyTimeline.merge: 시각 → 연락 묶음 → 아이 번호). 같은 시각이면 뒤에 넣은 행이 contact_log_id가 크다
    const ordered = c.rows.sort((p1, p2) => (p1.contacted_at !== p2.contacted_at ? (p1.contacted_at < p2.contacted_at ? -1 : 1)
      : p1.contact_group_id !== p2.contact_group_id ? (p1.contact_group_id < p2.contact_group_id ? -1 : 1) : p1.pet_id - p2.pet_id));
    // 주기 연락 상태를 FollowUpRule.after와 같게 따라간다 (모의 발송 문자 행은 상태를 바꾸지 않는다).
    // 2일차로 주기 연락을 끝내면 묶음을 다 넣은 뒤 후속 처리(C14)가 모의 발송 문자 행을 더한다 (수신 동의 있을 때)
    const rows = [];
    let state = 'NONE', count = 0, next = null;
    let pendingMock = null;
    ordered.forEach((x, i) => {
      rows.push(x);
      if (x.method === 'PHONE') {
        const day = x.contacted_at.slice(0, 10);
        if (x.result !== 'NO_ANSWER') { state = x.result; count = 0; next = null; }
        else if (state !== 'CLOSED') {
          if (state === 'NO_ANSWER' && next && before(day, next)) { next = x.next_contact_date || null; }
          else if (count + 1 >= 2) { count += 1; state = 'CLOSED'; next = null; if (owners[x.guardian_id - 1].sms_agreed) pendingMock ??= x; }
          else { count += 1; state = 'NO_ANSWER'; next = x.next_contact_date || null; }
        }
      }
      const groupEnds = i + 1 === ordered.length || ordered[i + 1].contact_group_id !== x.contact_group_id;
      if (groupEnds && pendingMock) { rows.push({ ...pendingMock, method: 'SMS', result: '', memo: '(후속 처리 모의 발송)' }); pendingMock = null; }
    });
    const within = c.visit && !before(addDays(c.due, MISS_THRESHOLD_DAYS), c.visit);
    // 같은 시각이면 나중에 넣은 행 (ConversionRule: 연락 시각 → contact_log_id 순, rows는 넣는 순서)
    const conv = within && rows.length ? rows.reduce((a, b) => (a.contacted_at > b.contacted_at ? a : b)) : null;
    for (const x of rows) {
      if (process.env.DUMMY_CONV_OUT) out.push(`${x.contact_group_id}|${x.method}|${x.result}|${x.pet_id}|${x === conv ? 1 : 0}`);
      // 대시보드처럼 도입 뒤 ~ 끝 날짜 연락만, 무지개다리 아이의 연락은 뺀다 (JdbcDashboardMetricsQuery, p.status = 'ACTIVE').
      // 적재하는 날 오전 연락은 아직 방문할 틈이 없어 전환 목표(매뉴얼 3-3)에 넣지 않는다 (DUMMY_CONV_OUT에는 있다)
      if (before(x.contacted_at.slice(0, 10), CRM_START) || before(END, x.contacted_at.slice(0, 10)) || petStatus.get(x.pet_id) === 'RAINBOW') continue;
      const k = (x.result || '(문자만)') + ' ' + x.method;
      stat[k] ??= [0, 0];
      stat[k][0]++;
      if (x === conv) stat[k][1]++;
    }
  }
  // DUMMY_CONV_OUT=파일 이면 연락 행마다 기대 전환(묶음|방법|결과|아이|0·1)을 써서 적재 뒤 DB와 행 단위로 대조할 수 있다
  if (process.env.DUMMY_CONV_OUT) writeFileSync(process.env.DUMMY_CONV_OUT, out.join(String.fromCharCode(10)));
  console.log(`기대 전환율 (도입 뒤 ~ ${END}): ` + Object.entries(stat).sort().map(([k, [n, m]]) => `${k} ${Math.round((1000 * m) / n) / 10}% (${m}/${n})`).join(', '));
}
// 적재 뒤 누락으로 남는 아이 (열린 주기 중 판정된 것, 모든 종류, 무지개다리 뺌). 예방약 · 선택 접종도 누락 탭에 나온다
{
  const missedBy = {};
  const all = new Set();
  for (const c of cycles) {
    if (c.visit !== null || c.p.status === 'RAINBOW' || !before(addDays(c.due, MISS_THRESHOLD_DAYS), JUDGE_DAY)) continue;
    (missedBy[c.code ?? 'GROOMING'] ??= new Set()).add(c.p.pet_id);
    all.add(c.p.pet_id);
  }
  console.log(`기대 누락 아이 ${all.size}마리: ` + Object.entries(missedBy).sort((a, b) => b[1].size - a[1].size).map(([k, s]) => `${k} ${s.size}`).join(', '));
}
// 미용을 다니는 아이만 (1회만 오고 끊긴 아이를 뺀 값, 참고용)
const groomers = (p) => p._groom && p._groom !== 'FEW';
const gPre = expectedMissRate('GROOMING', START, lastBefore, groomers);
const gPost = expectedMissRate('GROOMING', CRM_START, END, groomers);
console.log(`  (미용 다니는 아이만: 도입 전 ${gPre.rate}% (${gPre.m}/${gPre.n}), 도입 뒤 ${gPost.rate}% (${gPost.m}/${gPost.n}))`);


// 무지개다리 뒤 · 생년월일 전 기록은 지운다 (매뉴얼 4장)
const petById = new Map(pets.map((p) => [p.pet_id, p]));
const okDate = (r) => {
  const p = petById.get(r.pet_id);
  return !before(r.visit_date ?? r.contacted_at.slice(0, 10), p.birth_date) && alive(p, (r.visit_date ?? r.contacted_at.slice(0, 10)));
};
const vac = vaccinations.filter(okDate).sort((a, b) => a.pet_id - b.pet_id || a.visit_date.localeCompare(b.visit_date));
const gro = groomings.filter(okDate).sort((a, b) => a.pet_id - b.pet_id || a.visit_date.localeCompare(b.visit_date));
const con = contacts.filter(okDate).sort((a, b) => a.contacted_at.localeCompare(b.contacted_at));

// ---------------------------------------------------------------------
// 예약 (K26, POL-RSV-004~012 · 014 · 018 · 021). 다른 기록은 끝 날짜까지지만 예약은 적재하는 날부터 앞날도 만든다.
// - 지난 예약: '예약함' 연락 뒤 온 방문은 '방문함', 안 온 아이는 노쇼 · 취소 · 당일 취소. 연락 없이 데스크가 잡고 온 방문도 일부 '방문함'
// - 앞날 예약: 최근 '예약함' 연락에서 잡았지만 아직 안 온 아이, 적재하는 날부터 3주 안 예정인 아이 일부 ('예약됨')
// 다른 CSV가 그대로 나오게 예약은 따로 씨앗을 쓴다
// ---------------------------------------------------------------------
const rrnd = mulberry32(SEED + 7919);
const rChance = (p) => rrnd() < p;
const rInt = (lo, hi) => lo + Math.floor(rrnd() * (hi - lo + 1));
const rPick = (arr) => arr[Math.floor(rrnd() * arr.length)];
const rWorkTime = (d) => time(d, rInt(9, 18), rPick([0, 10, 20, 30, 40, 50]));
const toMin = (hm) => +hm.slice(0, 2) * 60 + +hm.slice(3, 5);
const hhmm = (m) => `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
// 예약 설정값은 V11 기본 데이터에서 읽는다 (POL-RSV-004 · 006 · 007)
const RSV_OPEN = toMin(seedSetting('RESERVATION_OPEN_TIME'));
const RSV_CLOSE = toMin(seedSetting('RESERVATION_CLOSE_TIME'));
const RSV_CLOSED = seedSetting('RESERVATION_CLOSED_WEEKDAYS').split(',').map((s) => s.trim());
const RSV_VACCINE_MIN = seedInt('RESERVATION_VACCINE_MINUTES');
const RSV_PER_SLOT = seedInt('RESERVATION_VACCINE_PER_SLOT');
const RSV_GROOM_MIN = Object.fromEntries(['SHORT', 'MEDIUM', 'LONG', 'CURLY'].map((c) => [c, seedInt(`RESERVATION_GROOM_MINUTES_${c}`)]));
const RSV_LAST_DAY = addDays(LOAD_DAY, 21); // 앞날 예약은 적재하는 날부터 3주 (POL-RSV-021의 2개월 안)
const WEEKDAY = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'];
const isOpenDay = (d) => !RSV_CLOSED.includes(WEEKDAY[new Date(toMs(d)).getUTCDay()]);
const nextOpenDay = (d) => { let x = d; while (!isOpenDay(x)) x = addDays(x, 1); return x; };
const rsvMinutes = (service, p) => (service === 'VACCINE' ? RSV_VACCINE_MIN : RSV_GROOM_MIN[p.coat_type_code]);
// 앞날 예약은 적재기가 예약 도메인 경로로 만들어 지난 시각이면 거절된다: 적재하는 날은 생성한 시각 2시간 뒤 칸부터
const LOAD_DAY_FROM = Math.ceil((toMin(NOW_KST.slice(11, 16)) + 120) / 30) * 30;

const reservations = [];
const rsvByDay = new Map(); // 날짜 → 그날 예약 (겹침 검사, 취소도 칸을 차지한 것으로 본다)
/** 같은 아이 같은 서비스가 겹치지 않고, 접종은 한 칸 2마리 · 미용은 미용사 1명당 1마리 (POL-RSV-007 · 008, ReservationRules) */
function fits(d, service, petId, groomer, s, e) {
  const overlap = (rsvByDay.get(d) ?? []).filter((r) => r.service_type === service && r._s < e && s < r._e);
  if (overlap.some((r) => r.pet_id === petId)) return false;
  if (service === 'VACCINE') return overlap.length < RSV_PER_SLOT;
  return !groomer || !overlap.some((r) => r.groomer_login_id === groomer); // 담당 미정은 겹침에 세지 않는다
}
function addReservation(p, service, codes, d, want, extra) {
  const groomer = service === 'GROOMING' && rChance(0.85) ? GROOMER : '';
  const dur = rsvMinutes(service, p);
  const starts = [];
  for (let s = d === LOAD_DAY ? Math.max(RSV_OPEN, LOAD_DAY_FROM) : RSV_OPEN; s + dur <= RSV_CLOSE; s += 30) starts.push(s);
  starts.sort((a, b) => Math.abs(a - want) - Math.abs(b - want) || a - b);
  const s = starts.find((x) => fits(d, service, p.pet_id, groomer, x, x + dur));
  if (s === undefined) return null; // 빈 칸 없음: 예약 없이 둔다
  const r = {
    pet_id: p.pet_id, service_type: service, vaccine_type_codes: service === 'VACCINE' ? codes.join(';') : '',
    reserved_on: d, start_time: hhmm(s), end_time: hhmm(s + dur), groomer_login_id: groomer, status: 'BOOKED',
    memo: rChance(0.1) ? rPick(['오후 방문 희망', '예민해서 천천히', '같이 오는 아이 있음', '주차 문의함']) : '',
    contact_group_id: '', created_by_login_id: rPick(DESKS), created_at: NOW_KST,
    canceled_at: '', canceled_by_login_id: '', no_show_marked_at: '', no_show_marked_by_login_id: '',
    ...extra, _s: s, _e: s + dur,
  };
  reservations.push(r);
  if (!rsvByDay.has(d)) rsvByDay.set(d, []);
  rsvByDay.get(d).push(r);
  return r;
}
/** 안 온 지난 예약: 노쇼(시작 30분 뒤부터 표시, POL-RSV-010) · 취소 · 당일 취소 (POL-RSV-009) */
function closeUnvisited(r) {
  const made = r.created_at.slice(0, 10);
  const k = rInt(1, 10);
  if (k <= 5) {
    r.status = 'NO_SHOW';
    r.no_show_marked_at = `${r.reserved_on} ${hhmm(Math.min(r._s + 30 + rInt(0, 6) * 10, 23 * 60))}:00`;
    r.no_show_marked_by_login_id = rPick(DESKS);
  } else if (k <= 8 && diffDays(made, r.reserved_on) >= 2) {
    r.status = 'CANCELED';
    r.canceled_at = rWorkTime(addDays(made, rInt(1, diffDays(made, r.reserved_on) - 1)));
    r.canceled_by_login_id = rPick(DESKS);
  } else {
    r.status = 'CANCELED_SAME_DAY';
    r.canceled_at = time(r.reserved_on, 9, rPick([0, 10, 20, 30, 40, 50])); // 영업 시작(첫 칸) 전 전화
    r.canceled_by_login_id = rPick(DESKS);
  }
}

const visitsOf = new Map(); // 아이|서비스 → 방문 (날짜순)
for (const v of vac) {
  const k = `${v.pet_id}|VACCINE`;
  if (!visitsOf.has(k)) visitsOf.set(k, []);
  visitsOf.get(k).push({ date: v.visit_date, code: v.vaccine_type_code, at: v.created_at });
}
for (const g of gro) {
  const k = `${g.pet_id}|GROOMING`;
  if (!visitsOf.has(k)) visitsOf.set(k, []);
  visitsOf.get(k).push({ date: g.visit_date, code: '', at: g.created_at });
}
const visitedOn = (petId, service, d) => (visitsOf.get(`${petId}|${service}`) ?? []).some((v) => v.date === d);
const usedVisits = new Set(); // 예약과 이은 방문 (아이|서비스|날짜)
const futureByKey = new Map(); // 아이|서비스 → 앞날 '예약됨' (한 아이 한 서비스에 하나)
// 앞날 예약은 적재하는 날이 오늘일 때만 만든다: 다른 날 적재하면 지난 시각이 되어 예약 경로가 거절한다
const canBookAhead = (p) => LOAD_DAY === NOW_KST.slice(0, 10) && p.status !== 'RAINBOW';

// 1. '예약함' 연락에서 잡은 예약 (POL-RSV-011). 같은 묶음의 한 아이 여러 접종은 한 예약 (POL-RSV-014), 같은 집 아이는 따로 (POL-RSV-018)
const bookedGroups = new Map();
for (const c of con) {
  if (c.result !== 'BOOKED' || before(c.contacted_at.slice(0, 10), CRM_START)) continue;
  const k = `${c.contact_group_id}|${c.pet_id}|${c.service_type}`;
  if (!bookedGroups.has(k)) bookedGroups.set(k, []);
  bookedGroups.get(k).push(c);
}
for (const rows of bookedGroups.values()) {
  const c = rows[0];
  const p = petById.get(c.pet_id);
  const service = c.service_type;
  const day = c.contacted_at.slice(0, 10);
  if (!rChance(0.85)) continue; // 예약 칸을 비우고 '예약함'만 저장한 연락 (POL-RSV-011)
  const codes = [...new Set(rows.map((x) => x.vaccine_type_code).filter(Boolean))];
  const extra = { contact_group_id: c.contact_group_id, created_by_login_id: c.created_by_login_id, created_at: c.contacted_at };
  const visit = (visitsOf.get(`${c.pet_id}|${service}`) ?? []).find((v) => before(day, v.date) && diffDays(day, v.date) <= 30
    && (service === 'GROOMING' || codes.includes(v.code)));
  if (visit) {
    const k = `${c.pet_id}|${service}|${visit.date}`;
    if (usedVisits.has(k) || !isOpenDay(visit.date)) continue; // 일요일 방문은 예약 없이 온 것으로 둔다
    if (addReservation(p, service, codes, visit.date, toMin(visit.at.slice(11, 16)) - 30, { ...extra, status: 'VISITED' })) usedVisits.add(k);
    continue;
  }
  const d = nextOpenDay(addDays(day, rInt(1, 7)));
  if (!alive(p, d) || visitedOn(c.pet_id, service, d)) continue;
  if (before(d, LOAD_DAY)) {
    const r = addReservation(p, service, codes, d, rInt(20, 36) * 30, extra);
    if (r) closeUnvisited(r);
  } else if (!before(RSV_LAST_DAY, d) && canBookAhead(p) && !futureByKey.has(`${c.pet_id}|${service}`)) {
    const r = addReservation(p, service, codes, d, rInt(20, 36) * 30, extra);
    if (r) futureByKey.set(`${c.pet_id}|${service}`, r);
  }
}

// 2. 연락 없이 데스크가 잡고 온 지난 방문 일부 (같은 날 여러 접종은 한 예약, POL-RSV-014)
const deskVisits = new Map();
for (const [k, list] of visitsOf) {
  const [petId, service] = k.split('|');
  for (const v of list) {
    if (before(v.date, CRM_START) || before(END, v.date)) continue;
    const vk = `${petId}|${service}|${v.date}`;
    if (!deskVisits.has(vk)) deskVisits.set(vk, { p: petById.get(Number(petId)), service, date: v.date, at: v.at, codes: [] });
    if (v.code) deskVisits.get(vk).codes.push(v.code);
  }
}
for (const [vk, v] of deskVisits) {
  if (usedVisits.has(vk) || !isOpenDay(v.date) || !rChance(0.3)) continue;
  const made = maxDate(CRM_START, addDays(v.date, -rInt(1, 14)));
  if (made === v.date) continue;
  // 일부는 며칠 전에 잡은 예약에 안 오고(노쇼 · 취소) 이날 온 것으로 둔다: 예약 지표의 노쇼 · 당일 취소가 0이 되지 않게
  if (rChance(0.12)) {
    const missed = nextOpenDay(addDays(made, rInt(1, Math.max(1, diffDays(made, v.date) - 1))));
    if (!before(missed, v.date) || visitedOn(v.p.pet_id, v.service, missed)) continue;
    const r = addReservation(v.p, v.service, v.codes, missed, rInt(20, 36) * 30, { created_at: rWorkTime(made) });
    if (r) closeUnvisited(r);
    continue;
  }
  if (addReservation(v.p, v.service, v.codes, v.date, toMin(v.at.slice(11, 16)) - 30,
    { status: 'VISITED', created_at: rWorkTime(made) })) usedVisits.add(vk);
}

// 3. 연락 없이 데스크가 잡은 앞날 예약: 적재하는 날부터 3주 안 예정인 열린 주기 일부. 접종은 아이마다 한 예약에 종류를 모은다
for (const c of openAfter) {
  const p = c.p;
  if (!canBookAhead(p) || before(RSV_LAST_DAY, c.due) || !rChance(0.25)) continue;
  const key = `${p.pet_id}|${c.service}`;
  const had = futureByKey.get(key);
  if (had) {
    // 연락에서 잡은 예약에는 종류를 합치지 않는다: 그 예약은 연락의 주기에서만 종류를 고르고, 합쳐도 주기가 '예약함'이 되지 않는다 (POL-RSV-011 · 014)
    if (c.service === 'VACCINE' && !had.contact_group_id && !had.vaccine_type_codes.split(';').includes(c.code)) had.vaccine_type_codes += `;${c.code}`;
    continue;
  }
  const d = nextOpenDay(maxDate(LOAD_DAY, addDays(c.due, rInt(-2, 3))));
  if (before(RSV_LAST_DAY, d)) continue;
  const r = addReservation(p, c.service, [c.code].filter(Boolean), d, rInt(20, 36) * 30, {});
  if (r) futureByKey.set(key, r);
}
reservations.sort((a, b) => a.reserved_on.localeCompare(b.reserved_on) || a._s - b._s || a.pet_id - b.pet_id);
{
  const n = (f) => reservations.filter(f).length;
  const pct = (a, b) => (b ? `${((a / b) * 100).toFixed(1)}%` : "-");
  const past = (r) => before(r.reserved_on, LOAD_DAY);
  const after = (r) => past(r) && !before(r.reserved_on, CRM_START) && petById.get(r.pet_id).status !== 'RAINBOW';
  const visited = n((r) => after(r) && r.status === 'VISITED');
  const noShow = n((r) => after(r) && r.status === 'NO_SHOW');
  const sameDay = n((r) => after(r) && r.status === 'CANCELED_SAME_DAY');
  const base = visited + noShow + sameDay;
  const ahead = reservations.filter((r) => !past(r));
  const perDay = [...new Set(ahead.map((r) => r.reserved_on))].map((d) => `${d.slice(5)} ${ahead.filter((r) => r.reserved_on === d).length}`);
  console.log(`예약: 지난 ${n(past)}건 (방문함 ${n((r) => past(r) && r.status === 'VISITED')} · 노쇼 ${n((r) => r.status === 'NO_SHOW')} · 취소 ${n((r) => r.status === 'CANCELED')} · 당일 취소 ${n((r) => r.status === 'CANCELED_SAME_DAY')}), `
    + `앞날 예약됨 ${ahead.length}건 (연락에서 ${ahead.filter((r) => r.contact_group_id).length})`);
  console.log(`  기대 예약 지표 (도입 뒤 ~ ${END}, 무지개다리 뺌): 방문 ${pct(visited, base)} · 노쇼 ${pct(noShow, base)} · 당일 취소 ${pct(sameDay, base)} (${base}건)`);
  console.log(`  앞날 날짜별: ${perDay.join(', ')}`);
}

// ---------------------------------------------------------------------
// CSV 쓰기
// ---------------------------------------------------------------------
function csv(rows, cols) {
  const esc = (v) => {
    const s = v === null || v === undefined ? '' : String(v);
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  return [cols.join(','), ...rows.map((r) => cols.map((c) => esc(r[c])).join(','))].join('\n') + '\n';
}
mkdirSync(OUT_DIR, { recursive: true });
const files = {
  'staff.csv': [staff, ['login_id', 'name', 'role', 'is_active']],
  'owners.csv': [owners, ['guardian_id', 'name', 'phone', 'sub_phone', 'preferred_contact', 'phone_status', 'phone_checked_at',
    'privacy_agreed', 'privacy_agreed_at', 'sms_agreed', 'sms_agreed_at', 'tag_no_contact', 'tag_sms_only', 'tag_sensitive',
    'tag_contact_time', 'contact_time_note', 'created_by_login_id', 'created_at']],
  'pets.csv': [pets, ['pet_id', 'guardian_id', 'name', 'species', 'breed_name', 'coat_type_code', 'birth_date', 'birth_date_estimated',
    'registration_no', 'has_pet_insurance', 'weight_kg', 'status', 'rainbow_at', 'contact_hold_until', 'contact_hold_by_pet_id',
    'created_by_login_id', 'created_at']],
  'vaccinations.csv': [vac, ['pet_id', 'vaccine_type_code', 'visit_date', 'memo', 'brought_by_phone', 'created_by_login_id', 'created_at']],
  'groomings.csv': [gro, ['pet_id', 'visit_date', 'memo', 'brought_by_phone', 'created_by_login_id', 'created_at']],
  'contacts.csv': [con, ['contact_group_id', 'guardian_id', 'pet_id', 'service_type', 'vaccine_type_code', 'method', 'result',
    'is_mock_sms', 'sms_template', 'sms_body', 'talked_with', 'memo', 'next_contact_date', 'contacted_at', 'created_by_login_id']],
  'reservations.csv': [reservations, ['pet_id', 'service_type', 'vaccine_type_codes', 'reserved_on', 'start_time', 'end_time',
    'groomer_login_id', 'status', 'memo', 'contact_group_id', 'created_by_login_id', 'created_at', 'canceled_at', 'canceled_by_login_id',
    'no_show_marked_at', 'no_show_marked_by_login_id']],
};
for (const [name, [rows, cols]] of Object.entries(files)) {
  writeFileSync(resolve(OUT_DIR, name), csv(rows, cols), 'utf8');
}
console.log(LOAD_DAY === NOW_KST.slice(0, 10)
  ? `적재하는 날(${LOAD_DAY}) 오전 연락: 보호자 ${todayStat.owners}명 · 아이 ${todayStat.pets.size}마리 / 그날 탭 후보(연락 없던 주기) 오늘 ${todayStat.todayTab.size}(그중 연락 ${todayStat.todayDone.size}) · 이번 주 ${todayStat.candidates.size}마리`
    + (todayStat.dropped ? ` — 생성한 시각(${NOW_KST.slice(11, 16)})보다 늦어 뺀 보호자 ${todayStat.dropped}명: 11시 뒤에 다시 만들면 다 들어간다` : '')
  : `끝 날짜 다음 날(${LOAD_DAY})이 오늘이 아니라 적재하는 날 오전 연락은 넣지 않았다`);
console.log(`끝 날짜 ${END}, 씨앗 ${SEED}`);
console.log(`owners ${owners.length}, pets ${pets.length}, vaccinations ${vac.length}, groomings ${gro.length}, contacts ${con.length}, staff ${staff.length}`);
console.log('breeds used:', [...new Set(pets.map((p) => p.breed_name))].join(', '));
