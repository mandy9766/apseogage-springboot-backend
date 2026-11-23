// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { DataSourceGroup } from '@/features/data-sources/DataSourceGroup'
import { PrototypeAiChat } from '@/features/ai-chat'
import { BusinessReserveEditor } from '@/features/business/BusinessReserveEditor'
import { useAlerts, useAlertPreferences, AlertCards, AlertPreview } from '@/features/alerts'
import { PrototypeDashboardInsights } from '@/features/dashboard/PrototypeDashboardInsights'
import { DiagnosticSummary } from '@/features/diagnostic-summary/DiagnosticSummary'
import { TwinDiagnosticSummary, TwinDiagnosticFlow } from '@/features/twin/TwinDiagnostics'
import { flowMonthHash, readFlowMonth } from '@/features/twin/monthSelection'
import { authFailure, useLogout, useSession } from '@/features/auth'
import {
  PROVIDER_LABELS, unlinkBlockedReason, useIdentities, useIdentityVerification,
  useLinkIdentity, useUnlinkIdentity, verificationFailureMessage, verificationLabel
} from '@/features/identity'
import {
  INDUSTRY_LABELS, roleLabel, useBusinessDetail, useBusinesses,
  useRestoreSelectedBusiness, useSelectedBusiness,
} from '@/features/business'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
const LFASSET = A;

/*
 * FE-022 — 아직 계약이 없어 연결하지 못한 구획의 사유.
 * `docs/FRONTEND_PROTOTYPE_CONTRACT.md` §10 — 구획은 원래 위치에 남기고, 미연동 버튼은
 * 비활성 사유를 표시하며 저장 성공을 가장하지 않는다.
 */
const ALERT_TYPE_OPTIONS = [
  ['SCENARIO_RISK_CHANGED', '계획의 위험이 커졌을 때'],
  ['SCENARIO_SAFETY_MARGIN_DROPPED', '현금이 부족해질 것 같을 때'],
  ['SALES_DROP', '매출이 평소보다 줄었을 때'],
  ['MATERIAL_COST_RATIO_SPIKE', '원재료비 비중이 늘었을 때'],
  ['SETTLEMENT_DELAY', '정산금이 늦게 들어올 때'],
  ['SETTLEMENT_AMOUNT_MISMATCH', '정산 금액이 맞지 않을 때'],
  ['RECURRING_COST_CHANGED', '반복 지출이 달라졌을 때'],
  ['LARGE_EXPENSE', '큰 지출이 갑자기 생길 때'],
  ['FORECAST_DEVIATION', '예상과 다른 흐름이 생겼을 때'],
];
(function () {
  const { Panel, Button, Badge, StatCard, LineChart, InsightItem, TipBox, Input, IconButton, Tabs } = prototypeWindow.DS;
  const A = n => LFASSET(n);

  prototypeWindow.FlowCard = function FlowCard({ tone = 'neutral', icon, label, value, items, note, style }) {
    const T = {
      neutral: ['var(--cream-200)', 'var(--warn-line)', 'var(--text-title)'],
      in: ['var(--decision-bg)', 'var(--decision-line)', 'var(--money-in)'],
      out: ['var(--danger-bg)', 'var(--danger-line)', 'var(--money-out)'],
      info: ['var(--blue-50)', 'var(--blue-200)', 'var(--blue-600)']
    }[tone];
    return (
      <div style={{
        background: T[0], border: '1px solid ' + T[1], borderRadius: 'var(--radius-lg)', padding: '15px 14px',
        display: 'flex', flexDirection: 'column', gap: 10, minWidth: 0, ...style
      }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 9 }}>
          <span style={{
            width: 26, height: 26, flex: '0 0 auto', borderRadius: 'var(--radius-pill)', background: 'var(--white)',
            border: '1px solid ' + T[1], display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: 14
          }}>{icon}</span>
          <span style={{ font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)', color: T[2], minWidth: 0 }}>{label}</span>
        </div>
        <span style={{ font: 'var(--fw-bold) 22px/1.2 var(--font-num)', color: T[2], whiteSpace: 'nowrap', letterSpacing: '-.01em', fontVariantNumeric: 'tabular-nums' }}>{value}</span>
        {items ? (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 5 }}>
            {items.map(i => (
              <div key={i.label} style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-body)' }}>· {i.label}</span>
                <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1.4 var(--font-num)', color: 'var(--text-body)', whiteSpace: 'nowrap' }}>{i.amount}</span>
              </div>
            ))}
          </div>
        ) : null}
        {note ? (
          <span style={{ marginTop: 'auto', paddingTop: 6, borderTop: '1px solid ' + T[1], font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span>
        ) : null}
      </div>
    );
  };

  prototypeWindow.FlowChart = function FlowChart({ labels, inflow, outflow, cum, height = 300 }) {
    const W = 1000, H = 300, L = 78, R = 18, T = 22, B = 40;
    const top = 14, bottom = -4;
    const y = v => T + (top - v) / (top - bottom) * (H - T - B);
    const n = labels.length;
    const step = (W - L - R) / n;
    const x = i => L + step * (i + 0.5);
    const grid = [14, 12, 8, 4, 0, -4];
    const bw = Math.min(11, step / 3.2);
    return (
      <svg viewBox={'0 0 ' + W + ' ' + H} style={{ width: '100%', height }}>
        {grid.map(g => (
          <g key={g}>
            <line x1={L} x2={W - R} y1={y(g)} y2={y(g)} stroke={g === 0 ? 'var(--line)' : 'var(--line-soft)'} strokeDasharray={g === 0 ? '' : '3 4'} />
            <text x={L - 8} y={y(g) + 4} textAnchor="end" style={{ font: 'var(--fw-regular) 10px var(--font-num)', fill: 'var(--text-muted)' }}>
              {g === 0 ? '0' : (g * 1000000).toLocaleString()}
            </text>
          </g>
        ))}
        {labels.map((l, i) => (
          <g key={l}>
            <rect x={x(i) - bw - 1} y={y(inflow[i])} width={bw} height={Math.max(2, y(0) - y(inflow[i]))} rx="2" fill="#7CC49A" />
            <rect x={x(i) + 1} y={y(0)} width={bw} height={Math.max(2, y(outflow[i]) - y(0))} rx="2" fill="#F19B95" />
            <text x={x(i) - bw / 2 - 1} y={y(inflow[i]) - 5} textAnchor="middle" style={{ font: 'var(--fw-bold) 9px var(--font-num)', fill: 'var(--text-body)' }}>{inflow[i].toFixed(1)}M</text>
            <text x={x(i) + bw / 2 + 1} y={y(outflow[i]) + 12} textAnchor="middle" style={{ font: 'var(--fw-bold) 9px var(--font-num)', fill: 'var(--money-out)' }}>{outflow[i].toFixed(1)}M</text>
            <text x={x(i)} y={H - 14} textAnchor="middle" style={{ font: 'var(--fw-regular) 9.5px var(--font-ui)', fill: 'var(--text-muted)' }}>{l}</text>
          </g>
        ))}
        <polyline fill="none" stroke="var(--blue-500)" strokeWidth="3" points={cum.map((v, i) => x(i) + ',' + y(v)).join(' ')} />
        {cum.map((v, i) => (
          <g key={i}>
            <circle cx={x(i)} cy={y(v)} r="3.2" fill="var(--white)" stroke="var(--blue-500)" strokeWidth="2" />
            <text x={x(i)} y={y(v) - 10} textAnchor="middle" style={{ font: 'var(--fw-bold) 11px var(--font-num)', fill: 'var(--blue-600)' }}>{v.toFixed(1)}M</text>
          </g>
        ))}
      </svg>
    );
  };

  function DonutBlock({ tone, title, total, parts }) {
    const color = tone === 'in' ? 'var(--money-in)' : 'var(--money-out)';
    const bg = tone === 'in' ? 'var(--decision-bg)' : 'var(--danger-bg)';
    const line = tone === 'in' ? 'var(--decision-line)' : 'var(--danger-line)';
    return (
      <div style={{ background: bg, border: '1px solid ' + line, borderRadius: 'var(--radius-lg)', padding: '14px 15px', display: 'flex', flexDirection: 'column', gap: 12 }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 9 }}>
          <span style={{
            width: 28, height: 28, borderRadius: 'var(--radius-pill)', background: 'var(--white)', border: '1px solid ' + line,
            display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: 13
          }}>{tone === 'in' ? '↓' : '↑'}</span>
          <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.4 var(--font-ui)', color }}>
            {title}<br /><span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-num)', color: 'var(--text-title)' }}>합계 {total}</span>
          </span>
        </div>
        <div style={{ display: 'flex', alignItems: 'center', gap: 16 }}>
          <prototypeWindow.Donut parts={parts} size={132} thickness={24} center={total.replace('+', '').replace('-', '')} sub={tone === 'in' ? '' : '(지출)'} centerColor={color} />
          <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: 9 }}>
            {parts.map(p => (
              <div key={p.label} style={{ display: 'flex', alignItems: 'flex-start', gap: 8 }}>
                <span style={{ width: 9, height: 9, borderRadius: 3, background: p.color, marginTop: 4, flex: '0 0 auto' }} />
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-body)' }}>
                  {p.label}<br />
                  <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-num)', color: 'var(--text-title)' }}>{p.amount}</span>
                  <span style={{ color: 'var(--text-muted)' }}> ({p.pct}%)</span>
                </span>
              </div>
            ))}
          </div>
        </div>
      </div>
    );
  }

  /* 이번 달 거래 내역 — 진단 요약에서 ‘자세히 보기’로 들어옵니다 */
  prototypeWindow.MonthDetail = function MonthDetail({ onBack, onClassify, onGoTab, live = true }) {
    const [tab, setTab] = React.useState('전체');
    const [page, setPage] = React.useState(1);
    const PER = 8;
    const goTab = t => { setTab(t); setPage(1); };
    const ROWS = live ? [] : [
      ['08.27', '카드 매출 입금', '신한카드 정산', '+412,000원', '카드 매출'],
      ['08.27', '현금 매출', '현금 주문 14건', '+96,000원', '현금 매출'],
      ['08.27', '배달앱 정산 입금', '배달의민족 정산', '+412,000원', '배달앱 정산'],
      ['08.26', '식자재 대금', '커피원두 도매', '-480,000원', '식자재'],
      ['08.26', '카드 매출 입금', '삼성카드 정산', '+318,500원', '카드 매출'],
      ['08.25', '직원 급여', '박OO 급여', '-1,450,000원', '인건비'],
      ['08.25', '직원 급여', '이OO 급여', '-1,050,000원', '인건비'],
      ['08.25', '대출 원리금', '운영자금 대출 상환', '-450,000원', '대출상환'],
      ['08.25', '카드 매출 입금', 'KB카드 정산', '+287,000원', '카드 매출'],
      ['08.23', '식자재 대금', '유제품 납품', '-215,000원', '식자재'],
      ['08.20', '배달앱 정산 입금', '배달의민족 정산', '+388,000원', '배달앱 정산'],
      ['08.19', '식자재 대금', '커피원두 도매', '-460,000원', '식자재'],
      ['08.17', '현금 매출', '단체 주문 1건 포함', '+2,180,000원', '현금 매출'],
      ['08.15', '공과금', '한국전력 요금', '-242,000원', '공과금'],
      ['08.15', '공과금', '상하수도 요금', '-64,000원', '공과금'],
      ['08.15', '공과금', '도시가스 요금', '-71,000원', '공과금'],
      ['08.13', '배달앱 정산 입금', '쿠팡이츠 정산', '+204,000원', '배달앱 정산'],
      ['08.10', '확인 필요', '김철수 출금', '-800,000원', null],
      ['08.01', '임대료', '망원빌딩 자동이체', '-1,800,000원', '임대료']
    ];
    const all = tab === '전체' ? ROWS
      : tab === '들어온 돈' ? ROWS.filter(r => r[3].startsWith('+'))
      : ROWS.filter(r => r[3].startsWith('-'));
    const pages = Math.max(1, Math.ceil(all.length / PER));
    const cur = Math.min(page, pages);
    const list = all.slice((cur - 1) * PER, cur * PER);

    return (
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 26 }}>
        <div style={{ display: 'flex', gap: 30, marginBottom: -4 }}>
          {['요약 리포트', '돈 흐름', '평소와 다른 점'].map(t => {
            const n = !live && t === '평소와 다른 점' ? 4 : 0;
            const on = t === '돈 흐름';
            return (
              <button type="button" className="diag-tab" key={t} onClick={() => onGoTab && onGoTab(t)} style={{
                all: 'unset', cursor: 'pointer', position: 'relative',
                display: 'flex', alignItems: 'center', gap: 6, padding: '0 0 12px',
                font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)',
                color: on ? 'var(--brand)' : 'var(--text-muted)',
                transition: 'color .22s ease'
              }}>
                {t}
                {n ? <span style={{
                  minWidth: 17, height: 17, padding: '0 5px', boxSizing: 'border-box', borderRadius: 9,
                  display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                  background: 'var(--ivory-100)', color: 'var(--text-muted)', font: 'var(--fw-bold) 10px/1 var(--font-num)'
                }}>{n}</span> : null}
                <span style={{
                  position: 'absolute', left: 0, right: 0, bottom: 0, height: 2,
                  background: 'var(--brand)', transformOrigin: 'left center',
                  transform: on ? 'scaleX(1)' : 'scaleX(0)',
                  opacity: on ? 1 : 0,
                  transition: 'transform .32s cubic-bezier(.2,.8,.2,1), opacity .24s ease'
                }} />
              </button>
            );
          })}
        </div>

        <div style={{ display: 'flex', alignItems: 'flex-end', gap: 14 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 16, alignItems: 'flex-start' }}>
            <button type="button" onClick={onBack} style={{
              all: 'unset', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', gap: 8,
              font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)'
            }}>
              <span style={{
                width: 30, height: 30, borderRadius: 15, display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                border: '1px solid var(--line-strong)', color: 'var(--text-title)', font: 'var(--fw-bold) 13px/1 var(--font-ui)'
              }}>‹</span>
              돌아가기
            </button>
            <span style={{ font: '700 24px/1.35 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>이번 달 거래 내역</span>
            {!live && <span style={{ color: 'var(--text-muted)' }}>예시 거래 · 미리보기</span>}
          </span>
        </div>

        <div style={{ display: 'flex' }}>
          {[
            ['들어온 돈', '15,300,000원', 'var(--money-in)'],
            ['나간 돈', '8,330,000원', 'var(--money-out)'],
            ['남은 돈', '6,970,000원', 'var(--text-title)'],
            ['거래 건수', ROWS.length + '건', 'var(--text-title)']
          ].map(([k, v, c], idx) => (
            <span key={k} style={{
              flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 6,
              paddingLeft: idx ? 26 : 0, marginLeft: idx ? 26 : 0,
              borderLeft: idx ? '1px solid var(--line-soft)' : 'none'
            }}>
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
              <span style={{ font: '700 22px/1.2 var(--font-num)', color: c, fontVariantNumeric: 'tabular-nums' }}>{live ? '자료 부족' : v}</span>
            </span>
          ))}
        </div>

        <div style={{ display: 'flex', flexDirection: 'column' }}>
          <span style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, padding: '18px 2px 20px' }}>
            {['전체', '들어온 돈', '나간 돈'].map(t => {
              const on = tab === t;
              return (
                <button type="button" key={t} disabled={live} onClick={() => goTab(t)} style={{
                  all: 'unset', cursor: live ? 'not-allowed' : 'pointer', opacity: live ? .45 : 1, padding: '8px 16px', borderRadius: 'var(--radius-pill)',
                  font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)',
                  background: on ? 'var(--ink-900)' : 'transparent',
                  border: '1px solid ' + (on ? 'var(--ink-900)' : 'var(--line-strong)'),
                  color: on ? 'var(--white)' : 'var(--text-body)'
                }}>{t}</button>
              );
            })}
          </span>
          <span style={{
            display: 'flex', alignItems: 'center', gap: 14, padding: '0 2px 9px',
            font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)'
          }}>
            <span style={{ width: 44 }}>날짜</span>
            <span style={{ flex: 1 }}>내역</span>
            <span style={{ width: 96 }}>분류</span>
            <span style={{ width: 104, textAlign: 'right' }}>금액</span>
            <span style={{ width: 34 }} />
          </span>
          {live && <p role="status" style={{ margin: 0, padding: '48px 2px', borderTop: '1px solid var(--line)', color: 'var(--text-muted)', font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)' }}>선택한 분석 기준의 거래 상세는 아직 제공되지 않아요.</p>}
          {list.map(([date, cat, name, amt, tag], k) => (
            <span key={date + name + k} style={{
              display: 'flex', alignItems: 'center', gap: 14, padding: '13px 2px',
              borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
            }}>
              <span style={{ width: 44, font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-num)', color: 'var(--text-muted)' }}>{date}</span>
              <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
                <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{name}</span>
                <span style={{ font: 'var(--fw-regular) 11px/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{cat}</span>
              </span>
              <span style={{ width: 96 }}>
                {tag ? (
                  <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-body)' }}>{tag}</span>
                ) : (
                  <span style={{
                    padding: '3px 7px', border: '1px solid var(--brand)',
                    font: 'var(--fw-bold) 10px/1.4 var(--font-ui)', color: 'var(--brand)'
                  }}>분류 필요</span>
                )}
              </span>
              <span style={{
                width: 104, textAlign: 'right', whiteSpace: 'nowrap',
                font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-num)', fontVariantNumeric: 'tabular-nums',
                color: amt.startsWith('+') ? 'var(--money-in)' : 'var(--text-title)'
              }}>{amt}</span>
              <span style={{ width: 34, textAlign: 'right' }}>
                <button type="button" onClick={() => onClassify && onClassify({ merchant: name, sub: cat, recent: amt, recentWhen: date })} style={{
                  all: 'unset', cursor: 'pointer', font: 'var(--fw-regular) 11px/1 var(--font-ui)',
                  color: 'var(--text-muted)', textDecoration: 'underline'
                }}>수정</button>
              </span>
            </span>
          ))}
          <span style={{ borderTop: '1px solid var(--line)' }} />

          <span style={{ display: 'flex', alignItems: 'center', gap: 12, paddingTop: 18 }}>
            <span style={{ flex: 1, font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
              {live ? '거래 내역 미제공' : `전체 ${all.length}건 중 ${(cur - 1) * PER + 1}–${Math.min(cur * PER, all.length)}건`}
            </span>
            <span style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
              <button type="button" disabled={live} onClick={() => setPage(Math.max(1, cur - 1))} style={{
                all: 'unset', cursor: cur === 1 ? 'default' : 'pointer',
                width: 28, height: 28, boxSizing: 'border-box', display: 'inline-flex',
                alignItems: 'center', justifyContent: 'center', border: '1px solid var(--line)',
                font: 'var(--fw-bold) 12px/1 var(--font-ui)',
                color: cur === 1 ? 'var(--ink-300)' : 'var(--text-title)'
              }}>‹</button>
              {Array.from({ length: live ? 0 : pages }, (_, k) => k + 1).map(n => (
                <button type="button" key={n} onClick={() => setPage(n)} style={{
                  all: 'unset', cursor: 'pointer',
                  width: 28, height: 28, boxSizing: 'border-box', display: 'inline-flex',
                  alignItems: 'center', justifyContent: 'center',
                  background: n === cur ? 'var(--ink-900)' : 'transparent',
                  border: '1px solid ' + (n === cur ? 'var(--ink-900)' : 'var(--line)'),
                  color: n === cur ? 'var(--white)' : 'var(--text-muted)',
                  font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)'
                }}>{n}</button>
              ))}
              <button type="button" disabled={live} onClick={() => setPage(Math.min(pages, cur + 1))} style={{
                all: 'unset', cursor: cur === pages ? 'default' : 'pointer',
                width: 28, height: 28, boxSizing: 'border-box', display: 'inline-flex',
                alignItems: 'center', justifyContent: 'center', border: '1px solid var(--line)',
                font: 'var(--fw-bold) 12px/1 var(--font-ui)',
                color: cur === pages ? 'var(--ink-300)' : 'var(--text-title)'
              }}>›</button>
            </span>
          </span>
        </div>
      </div>
    );
  };

  /* 30일 잔액 곡선 계산 방식 — 개발 설명용 */
  prototypeWindow.ForecastHowto = function ForecastHowto({ onClose }) {
    const H = ({ children }) => (
      <span style={{ font: 'var(--fw-bold) var(--fs-body)/1.4 var(--font-ui)', color: 'var(--text-title)', paddingTop: 6 }}>{children}</span>
    );
    const P = ({ children }) => (
      <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.8 var(--font-ui)', color: 'var(--text-body)', textWrap: 'pretty' }}>{children}</span>
    );
    const Item = ({ k, children }) => (
      <span style={{ display: 'flex', gap: 10, padding: '9px 0', borderTop: '1px solid var(--line-soft)' }}>
        <span style={{ width: 92, flex: '0 0 auto', font: 'var(--fw-bold) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-title)' }}>{k}</span>
        <span style={{ flex: 1, minWidth: 0, font: 'var(--fw-regular) var(--fs-sm)/1.7 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>{children}</span>
      </span>
    );
    return (
      <DS.Modal width={720} title="30일 잔액 곡선은 어떻게 계산하나요" onClose={onClose}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12, maxHeight: 560, overflow: 'auto', paddingRight: 4 }}>
          <P>오늘 잔액 + 앞으로 들어올 돈 − 앞으로 나갈 돈을 날짜별로 누적한 값입니다. 세 종류의 돈을 각각 다른 방법으로 구합니다.</P>

          <H>1. 확정된 돈 — 계산이 아니라 조회</H>
          <P>이미 벌어진 일이라 예측이 필요 없습니다.</P>
          <span style={{ display: 'flex', flexDirection: 'column' }}>
            <Item k="오늘 잔액">계좌 API의 잔액 조회.</Item>
            <Item k="들어올 정산금">POS 결제 내역 중 아직 계좌에 입금되지 않은 건. 카드사별 정산 주기(신한 2영업일, 배민 주 1회 등)를 표로 갖고 있으면 입금일이 나옵니다. 화면의 418만원이 이것입니다.</Item>
            <Item k="나갈 고정비">계좌 거래내역에서 이미 찾아둔 반복 항목. 임대료 매월 1일, 급여 25일처럼 날짜와 금액이 정해져 있습니다.</Item>
          </span>
          <P>30일 곡선의 굴곡 대부분이 이 두 가지에서 나옵니다. 머신러닝이 전혀 필요 없는 부분이고, 정확도도 높습니다.</P>

          <H>2. 예측이 필요한 돈 — 앞으로의 매출</H>
          <P>이것만 진짜 예측입니다. 방법은 단순한 순서로 세 가지입니다.</P>
          <P>가장 단순한 방법은 <b>요일별 평균</b>입니다. 지난 8주치 월요일 매출을 평균 내서 다음 월요일에 넣습니다. 카페처럼 요일 패턴이 강한 업종에서는 이것만으로도 꽤 맞습니다. 여기에 월별 계수를 곱하면(12월 1.18배, 1월 0.85배 같은) 계절성까지 들어갑니다. 구현은 SQL 집계 몇 줄입니다.</P>
          <P>다음 단계는 <b>이동평균 + 추세</b>입니다. 최근 4주가 그 이전 8주보다 계속 높으면 상승 추세로 보고 기울기를 반영합니다.</P>
          <P>더 정교하게 가려면 <b>Prophet이나 SARIMA</b> 같은 시계열 모델을 씁니다. 다만 소상공인 1년치 데이터(365일)로는 계절성을 한 번밖에 못 봐서, 요일별 평균 대비 이득이 크지 않습니다. 초기에는 요일별 평균으로 시작하고, 데이터가 2년 쌓이면 모델을 바꾸는 게 현실적입니다.</P>

          <H>3. 지키고 싶은 300만원 선</H>
          <P>사용자가 온보딩에서 입력한 값입니다. 계산이 아니라 설정값입니다.</P>

          <H>계산 순서</H>
          <pre style={{
            margin: 0, padding: '16px 18px', background: 'var(--ivory-100)', overflow: 'auto', flex: '0 0 auto',
            font: "var(--fw-regular) 12px/1.8 var(--font-num)", color: 'var(--text-title)'
          }}>{'잔액[0] = 오늘 잔액\nfor 날짜 d in 1..30:\n    잔액[d] = 잔액[d-1]\n            + 정산예정[d]        (확정)\n            + 예상매출[d]        (예측)\n            - 고정비[d]          (확정)\n            - 예상변동비[d]      (매출 × 원가율)'}</pre>
          <P>식자재비는 매출에 비례하니 예상 매출에 원가율(과거 1년 평균)을 곱해서 뺍니다.</P>

          <H>서버 구조</H>
          <P>매일 새벽 배치로 전 사용자의 30일 곡선을 미리 계산해 저장해두면, 사장님이 화면을 열 때는 조회만 하면 됩니다. 하루 중 새 거래가 들어오면 그 부분만 갱신합니다. 사용자당 30개 행이라 저장 부담은 없습니다.</P>

          <H>주의할 점 셋</H>
          <span style={{ display: 'flex', flexDirection: 'column' }}>
            <Item k="예측 구간">지금은 선 하나만 있는데, 실제로는 “9월 25일 잔액 690만원”이 아니라 “500만~880만원 사이”입니다. 회색 띠로 범위를 깔면 정직합니다.</Item>
            <Item k="확정과 예측">앞쪽 열흘은 정산 입금이 확정돼 있어 거의 정확하고, 뒤쪽 스무날은 매출 예측이 섞여 흐릿합니다. 선을 앞은 실선, 뒤는 점선으로 하는 방법이 있습니다.</Item>
            <Item k="데이터 부족">3개월 미만이면 요일 평균이 불안정합니다. 이 경우 곡선 대신 “아직 예측하기엔 자료가 부족해요”를 보여주는 게 맞습니다.</Item>
          </span>
        </div>
      </DS.Modal>
    );
  };

  prototypeWindow.FirstDashboard = function FirstDashboard({ onDetail, onPlanned, tab: forced, live = false }) {
    const MONTHS = ['9월', '10월', '11월', '12월', '1월', '2월', '3월', '4월', '5월', '6월', '7월', '8월'];
    const SALES = prototypeWindow.SALES_M;
    const maxS = Math.max(...SALES);
    const avgS = SALES.reduce((a, b) => a + b, 0) / SALES.length;
    const peakK = SALES.indexOf(Math.max(...SALES));
    /* 달마다 저장된 실적 — 그래프를 누르면 돈 흐름 탭에서 이 값을 봅니다 */
    const SPEND = [820, 866, 940, 1010, 798, 774, 812, 866, 903, 962, 946, 1030];
    const [focusM, setFocusM] = React.useState(11);
    /* #first-flow?month=YYYY-MM 으로 돌아오면 그 달을 연다 (S15P21A308-492). */
    const [liveMonth, setLiveMonth] = React.useState(() => readFlowMonth(prototypeWindow.location.hash));
    const rememberMonth = month => {
      setLiveMonth(month);
      if (prototypeWindow.location.hash.split('?')[0] === '#first-flow')
        prototypeWindow.history.replaceState(null, '', flowMonthHash(month));
    };
    /* 고른 달에 맞춰 아래 내용도 함께 바뀝니다 */
    const NOW_M = 11;
    const isNow = focusM === NOW_M;
    const mName = MONTHS[focusM];
    const mNum = parseInt(mName, 10);
    const mScale = SPEND[focusM] / SPEND[NOW_M];
    const scaleWon = v => Math.round(v * mScale / 10000) * 10000;
    const wonStr = v => v.toLocaleString() + '원';
    const outRows = [
      [mNum + '.15', '공과금', '전기·수도·가스', scaleWon(377000), '13일 뒤'],
      [mNum + '.25', '직원 급여', '박OO · 이OO', scaleWon(2500000), '23일 뒤'],
      [mNum + '.25', '대출 원리금', '운영자금 대출', scaleWon(450000), '23일 뒤'],
      [(isNow ? (mNum % 12 + 1) : mNum) + '.1', '임대료', '망원빌딩', scaleWon(1800000), '29일 뒤']
    ];
    const outSum = outRows.reduce((a2, r2) => a2 + r2[3], 0);
    const inRows = [
      [mNum + '.27', '배달의민족', '주간 정산', scaleWon(1680000), null],
      [mNum + '.28', '신한카드', '카드 매출 정산', scaleWon(1240000), null],
      [mNum + '.27', '삼성카드', '카드 매출 정산', scaleWon(862000), null],
      [isNow ? '미정' : mNum + '.30', 'KB카드', '카드 매출 정산', scaleWon(400000), isNow ? '2일 늦어요' : null]
    ];
    const inSum = inRows.reduce((a2, r2) => a2 + r2[3], 0);
    const costRows = [['식자재', 3200000, '+13%'], ['인건비', 2500000, '0%'], ['임대료', 1800000, '+6%'],
      ['대출상환', 450000, '0%'], ['공과금', 380000, '+9%']].map(c2 => [c2[0], scaleWon(c2[1]), c2[2]]);
    const costSum = costRows.reduce((a2, r2) => a2 + r2[1], 0);
    const lowK = SALES.indexOf(Math.min(...SALES));
    const COST = [
      ['식자재', 3200000, 38],
      ['인건비', 2500000, 30],
      ['임대료', 1800000, 22],
      ['대출상환', 450000, 5],
      ['공과금', 380000, 5]
    ];
    const CAL = [
      [1, '임대료', '-180만'],
      [10, '카드 정산', '+310만'],
      [15, '공과금', '-38만'],
      [25, '급여 · 대출', '-295만']
    ];
    const calDays = Object.fromEntries(CAL.map(c => [c[0], c]));

    const MoreLink = ({ label, onClick }) => (
      <button type="button" onClick={onClick} style={{
        all: 'unset', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', gap: 9,
        font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)', color: 'var(--brand)'
      }}>
        {label}
        <span style={{
          width: 30, height: 30, borderRadius: 15, flex: '0 0 auto', boxSizing: 'border-box',
          display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
          background: 'var(--brand)', color: 'var(--white)',
          font: 'var(--fw-bold) 14px/1 var(--font-ui)',
          animation: 'lfNudge 1.8s cubic-bezier(.4,0,.2,1) infinite'
        }}>›</span>
      </button>
    );

    const Section = ({ title, note, right, children }) => (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
        <div style={{ display: 'flex', alignItems: 'baseline', gap: 12 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
            <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{title}</span>
            {note ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span> : null}
          </span>
          {right}
        </div>
        {children}
      </div>
    );


    const notifications = useAlerts();
    const won = n => n.toLocaleString() + '원';
    const [tab, setTab] = React.useState(forced || '요약 리포트');
    const [howto, setHowto] = React.useState(false);
    React.useEffect(() => { if (forced) setTab(forced); }, [forced]);

    return (
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 48 }}>

        {/* 하위 탭 */}
        <div style={{ display: 'flex', gap: 30, marginBottom: -4 }}>
          {['요약 리포트', '돈 흐름', '평소와 다른 점'].map(t => {
            const on = tab === t;
            const n = t === '평소와 다른 점' ? (notifications.list.isError ? 0 : notifications.list.data?.unreadCount || 0) : 0;
            return (
              <button type="button" className="diag-tab" key={t} onClick={() => setTab(t)} style={{
                all: 'unset', cursor: 'pointer', position: 'relative',
                display: 'flex', alignItems: 'center', gap: 6, padding: '0 0 12px',
                font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)',
                color: on ? 'var(--brand)' : 'var(--text-muted)',
                transition: 'color .22s ease'
              }}>
                {t}
                {n ? <span style={{
                  minWidth: 17, height: 17, padding: '0 5px', boxSizing: 'border-box', borderRadius: 9,
                  display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                  background: on ? 'var(--brand)' : 'var(--ivory-100)',
                  color: on ? 'var(--white)' : 'var(--text-muted)', font: 'var(--fw-bold) 10px/1 var(--font-num)',
                  transition: 'background .22s ease, color .22s ease'
                }}>{n}</span> : null}
                <span style={{
                  position: 'absolute', left: 0, right: 0, bottom: 0, height: 2,
                  background: 'var(--brand)', transformOrigin: 'left center',
                  transform: on ? 'scaleX(1)' : 'scaleX(0)',
                  opacity: on ? 1 : 0,
                  transition: 'transform .32s cubic-bezier(.2,.8,.2,1), opacity .24s ease'
                }} />
              </button>
            );
          })}
        </div>

        {/* 요약 리포트에서 들어온 탭은 돌아갈 자리를 준다 — 탭 줄만으로는 되돌아가는 길로 읽히지 않는다. */}
        {tab !== '요약 리포트' ? (
          <button type="button" onClick={() => setTab('요약 리포트')} style={{
            all: 'unset', cursor: 'pointer', alignSelf: 'flex-start', display: 'inline-flex', alignItems: 'center', gap: 8, marginBottom: -24,
            font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)'
          }}>
            <span style={{
              width: 30, height: 30, borderRadius: 15, display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
              border: '1px solid var(--line-strong)', color: 'var(--text-title)', font: 'var(--fw-bold) 13px/1 var(--font-ui)'
            }}>‹</span>
            요약 리포트로 돌아가기
          </button>
        ) : null}

        {tab === '요약 리포트' ? (<>
        {live ? <TwinDiagnosticSummary onFlow={month => { setLiveMonth(month); setTab('돈 흐름'); }} /> : <>
{/* 한 줄 진단 */}
        <DiagnosticSummary />

        {/* 이번 달 요약 */}
        <Section title="8월 1일부터 오늘까지 실제로 오간 돈"
          right={<MoreLink label="돈 흐름 보기" onClick={() => setTab('돈 흐름')} />}>
          <div style={{ display: 'flex' }}>
            {[
              ['들어온 돈', '15,300,000원', 'var(--money-in)', '지난달보다 +11%'],
              ['나간 돈', '8,330,000원', 'var(--money-out)', '지난달과 비슷'],
              ['남은 돈', '6,970,000원', 'var(--text-title)', '월평균 697만원'],
              ['오늘 잔액', '10,000,000원', 'var(--text-title)', '사업계좌 · 14:03 기준']
            ].map(([k, v, c, note], idx) => (
              <span key={k} style={{
                flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 6,
                paddingLeft: idx ? 26 : 0, borderLeft: idx ? '1px solid var(--line-soft)' : 'none',
                marginLeft: idx ? 26 : 0
              }}>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                <span style={{ font: '700 24px/1.2 var(--font-num)', color: c, fontVariantNumeric: 'tabular-nums' }}>{v}</span>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span>
              </span>
            ))}
          </div>
        </Section>

        {/* 매출 흐름 */}
        <Section title="달마다 들어온 돈" note="지난 1년 동안 달마다 얼마씩 벌었는지 보여드려요."
          right={<span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>단위: 만원</span>}>
          <div style={{ position: 'relative', display: 'flex', alignItems: 'flex-end', gap: 10, height: 158, paddingTop: 18 }}>
            {/* 평균선 */}
            <span style={{
              position: 'absolute', left: 0, right: 0, bottom: 27 + Math.round((avgS / maxS) * 104),
              height: 0, borderTop: '1px dashed var(--ink-300)'
            }} />
            <span style={{
              position: 'absolute', left: 0, top: 0,
              font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)'
            }}>평균 {Math.round(avgS).toLocaleString()}</span>

            {SALES.map((v, k) => {
              const now = k === SALES.length - 1;
              const peak = k === peakK, low = k === lowK;
              const mark = peak ? ['최고', 'var(--brand)'] : low ? ['최저', 'var(--blue-500)'] : null;
              return (
                <button type="button" key={MONTHS[k]}
                  onClick={() => { setFocusM(k); setTab('돈 흐름'); }}
                  title={MONTHS[k] + ' 돈 흐름 보기'}
                  style={{
                    all: 'unset', cursor: 'pointer',
                    flex: 1, position: 'relative', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 7
                  }}>
                  {mark ? (
                    <span style={{
                      position: 'absolute', top: -18, padding: '2px 6px', whiteSpace: 'nowrap',
                      background: mark[1], color: 'var(--white)',
                      font: 'var(--fw-bold) 9px/1.4 var(--font-ui)'
                    }}>{mark[0]}</span>
                  ) : null}
                  <span style={{
                    font: 'var(--fw-bold) 11px/1 var(--font-num)',
                    color: mark || now ? 'var(--text-title)' : 'var(--text-muted)', fontVariantNumeric: 'tabular-nums'
                  }}>{v.toLocaleString()}</span>
                  <span style={{
                    width: '100%', height: Math.round((v / maxS) * 104),
                    background: mark ? mark[1] : now ? 'var(--ink-900)' : 'var(--ink-300)'
                  }} />
                  <span style={{
                    font: 'var(--fw-' + (now ? 'bold' : 'regular') + ') 11px/1 var(--font-ui)',
                    color: now ? 'var(--text-title)' : 'var(--text-muted)'
                  }}>{MONTHS[k]}{now ? ' · 이번 달' : ''}</span>
                </button>
              );
            })}
          </div>
        </Section>

        
        </>}
        {/* 이상 변화 미리보기 */}
        <Section title="평소보다 눈에 띄는 날이 있어요"
          right={<MoreLink label={(notifications.list.data?.page.totalElements ?? '—') + '건 모두 보기'} onClick={() => setTab('평소와 다른 점')} />}>
          {/* 미리보기 클릭은 탭 이동만 한다. 읽음 처리는 버튼으로만 — 이동 직후 "새로 확인할 알림이 없어요" 가 뜨지 않게. */}
          <AlertPreview onOpen={id => { notifications.selectAlert(id); setTab('평소와 다른 점'); }} />
        </Section>
</>) : null}

        {howto ? <prototypeWindow.ForecastHowto onClose={() => setHowto(false)} /> : null}

        {tab === '돈 흐름' ? (live ? <TwinDiagnosticFlow initialMonth={liveMonth} onMonthChange={rememberMonth} onDetail={onDetail} onPlanned={onPlanned} /> : <>

        {/* 달마다 저장된 실적 */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <span style={{ display: 'flex', alignItems: 'baseline', gap: 10 }}>
            <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>달마다 오간 돈 · 예시</span>
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>단위: 만원</span>
          </span>

          <span style={{ display: 'flex', gap: 4, paddingTop: 20 }}>
            {MONTHS.map((m, k) => {
              const on = k === focusM;
              const today = k === NOW_M;
              return (
                <button type="button" key={m} onClick={() => setFocusM(k)} style={{
                  all: 'unset', cursor: 'pointer', position: 'relative', flex: 1, minWidth: 0, boxSizing: 'border-box',
                  display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 6, padding: '10px 0 9px',
                  background: on ? 'var(--ink-900)' : 'var(--ivory-100)',
                  outline: today && !on ? '1px solid var(--brand)' : 'none', outlineOffset: -1,
                  transition: 'background .16s'
                }}>
                  {today ? (
                    <span style={{
                      position: 'absolute', top: -19, left: '50%', transform: 'translateX(-50%)',
                      display: 'inline-flex', flexDirection: 'column', alignItems: 'center'
                    }}>
                      <span style={{
                        padding: '3px 8px', whiteSpace: 'nowrap',
                        background: 'var(--brand)', color: 'var(--white)',
                        font: 'var(--fw-bold) 10px/1.4 var(--font-ui)', letterSpacing: '.04em'
                      }}>오늘 · {m}</span>
                      <span style={{
                        width: 0, height: 0,
                        borderLeft: '4px solid transparent', borderRight: '4px solid transparent',
                        borderTop: '4px solid var(--brand)'
                      }} />
                    </span>
                  ) : null}
                  <span style={{
                    font: 'var(--fw-bold) 11px/1 var(--font-ui)',
                    color: on ? 'var(--white)' : 'var(--text-muted)'
                  }}>{m}</span>
                  <span style={{
                    font: 'var(--fw-bold) 12px/1 var(--font-num)', fontVariantNumeric: 'tabular-nums',
                    color: on ? 'var(--white)' : 'var(--text-title)'
                  }}>{(SALES[k] - SPEND[k]).toLocaleString()}</span>
                </button>
              );
            })}
          </span>

        </div>

        {/* 지금 쓸 수 있는 돈 */}
        <div style={{ display: 'flex', alignItems: 'flex-start', gap: 34, paddingBottom: 28, borderBottom: '1px solid var(--line)' }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 10 }}>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
              {isNow ? '지금 마음 편히 쓸 수 있는 돈' : mName + '에 실제로 남은 돈'}
            </span>
            <span style={{ font: '700 44px/1.1 var(--font-num)', color: 'var(--text-title)', fontVariantNumeric: 'tabular-nums', letterSpacing: '-.02em' }}>
              {isNow ? '2,190,000원' : wonStr((SALES[focusM] - SPEND[focusM]) * 10000)}
            </span>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.75 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>
              {isNow
                ? '통장에 1,000만원이 있지만, 이번 달 남은 고정비 610만원과 부가세로 떼둘 172만원을 빼면 이만큼이 남아요.'
                : mName + '에는 ' + SALES[focusM].toLocaleString() + '만원이 들어오고 ' + SPEND[focusM].toLocaleString() + '만원이 나갔어요. 지난 달이라 확정된 숫자예요.'}
            </span>
          </span>
        </div>

        {/* 고른 달 요약 */}
        <div style={{ paddingBottom: 28, borderBottom: '1px solid var(--line)' }}>
          <span key={'fm' + focusM} style={{
            display: 'flex', animation: 'lfRise .3s cubic-bezier(.22,.8,.2,1) both'
          }}>
            {[
              [MONTHS[focusM] + ' 들어온 돈', SALES[focusM], 'var(--money-in)'],
              [MONTHS[focusM] + ' 나간 돈', -SPEND[focusM], 'var(--money-out)'],
              [MONTHS[focusM] + ' 남은 돈', SALES[focusM] - SPEND[focusM], 'var(--text-title)'],
              ['평균보다', (SALES[focusM] - SPEND[focusM]) - Math.round(SALES.reduce((a2, b2, k2) => a2 + b2 - SPEND[k2], 0) / 12), null,
                '보통 달에는 ' + Math.round(SALES.reduce((a2, b2, k2) => a2 + b2 - SPEND[k2], 0) / 12).toLocaleString() + '만원이 남아요']
            ].map(([k2, v, c, note], idx) => (
              <span key={k2} style={{
                flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 6,
                paddingLeft: idx ? 24 : 0, marginLeft: idx ? 24 : 0,
                borderLeft: idx ? '1px solid var(--line-soft)' : 'none'
              }}>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>{k2}</span>
                <span style={{
                  font: '700 24px/1.15 var(--font-num)', fontVariantNumeric: 'tabular-nums',
                  color: c || (v < 0 ? '#1B62D4' : 'var(--money-in)')
                }}>{(v > 0 && c === null ? '+' : '') + v.toLocaleString()}만원{c === null ? (v < 0 ? ' 적어요' : ' 많아요') : ''}</span>
                {note ? (
                  <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span>
                ) : null}
              </span>
            ))}
          </span>
        </div>

        {/* 앞으로 30일 */}
        <Section title={isNow ? '앞으로 30일, 통장에 남는 돈' : mName + ' 한 달, 통장에 남은 돈'}
          note={isNow
            ? '지금까지의 흐름대로 흘러가면 이렇게 돼요. ' + mNum + '월 25일에 가장 적게 남아요.'
            : mName + '에 실제로 오간 돈이에요. ' + mNum + '월 25일에 가장 적게 남았어요.'}
          right={<span style={{ display: 'flex', gap: 16, font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
            <span style={{ display: 'flex', alignItems: 'center', gap: 5 }}>
              <span style={{ width: 14, height: 2, background: 'var(--ink-900)' }} />{isNow ? '예상 잔액' : '실제 잔액'}
            </span>
            <span style={{ display: 'flex', alignItems: 'center', gap: 5 }}>
              <span style={{ width: 14, height: 0, borderTop: '1px dashed #D92D20' }} />지키고 싶은 300만원
            </span>
            <button type="button" onClick={() => setHowto(true)} title="어떻게 계산하나요?" style={{
              all: 'unset', cursor: 'pointer', width: 20, height: 20, borderRadius: 10, boxSizing: 'border-box',
              display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
              border: '1px solid var(--line-strong)', color: 'var(--text-muted)',
              font: 'var(--fw-bold) 11px/1 var(--font-ui)'
            }}>?</button>
          </span>}>
          {(() => {
            const DAYS = [
              [1, -1800000], [3, 0], [5, 0], [7, 310000], [10, 1240000], [12, 0], [14, 862000],
              [15, -377000], [17, 0], [19, -480000], [21, 310000], [23, -215000],
              [25, -2950000], [27, 690000], [29, 0], [30, 420000]
            ];
            let bal = Math.round(10000000 * mScale);
            // Preview-only illustration; live route reads immutable monthly transactions.
            const pts = DAYS.map(([day, amount], index) => {
              const d = Math.min(28, Math.max(1, day + ((focusM + index) % 3) - 1));
              const delta = Math.round(amount * mScale * (0.75 + ((focusM * 3 + index) % 7) / 10));
              return { d, delta };
            }).sort((a, b) => a.d - b.d).map(({ d, delta }) => { bal += delta; return { d, bal, delta }; });
            const floorV = 3000000;
            const lows = pts.reduce((m, p) => (p.bal < m.bal ? p : m), pts[0]);
            const W = 1180, H = 176;
            const yMin = Math.min(...pts.map(p => p.bal), floorV) * 0.86;
            const yMax = Math.max(...pts.map(p => p.bal)) * 1.06;
            const px = i => 6 + i * ((W - 12) / (pts.length - 1));
            const py = v => H - ((v - yMin) / (yMax - yMin)) * H;
            const line = pts.map((p, i) => px(i).toFixed(1) + ',' + py(p.bal).toFixed(1)).join(' ');
            const area = '6,' + H + ' ' + line + ' ' + (W - 6) + ',' + H;
            const lowI = pts.indexOf(lows);
            return (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 9 }}>
                <div style={{ position: 'relative', paddingTop: 26 }}>
                  <svg viewBox={'0 0 ' + W + ' ' + H} width="100%" height={H} preserveAspectRatio="none" style={{ display: 'block', overflow: 'visible' }}>
                    <rect x="0" y={py(floorV)} width={W} height={Math.max(0, H - py(floorV))} fill="#FDF1F0" />
                    <line x1="0" y1={py(floorV)} x2={W} y2={py(floorV)} stroke="#D92D20" strokeWidth="1" strokeDasharray="5 4" />
                    <polygon points={area} fill="var(--ivory-100)" />
                    <polyline points={line} fill="none" stroke="var(--ink-900)" strokeWidth="2" />
                    {pts.map((p, i) => (
                      <circle key={p.d} cx={px(i)} cy={py(p.bal)} r={i === lowI ? 5 : 2.4}
                        fill={i === lowI ? '#D92D20' : 'var(--ink-900)'}
                        stroke={i === lowI ? 'var(--white)' : 'none'} strokeWidth="1.6" />
                    ))}
                  </svg>
                  <span style={{
                    position: 'absolute', left: (px(lowI) / W * 100) + '%', top: (26 + py(lows.bal) - 10) + 'px',
                    transform: 'translate(-50%, -100%)', whiteSpace: 'nowrap',
                    display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 3
                  }}>
                    <span style={{
                      padding: '5px 10px', background: '#D92D20', color: 'var(--white)',
                      display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 2
                    }}>
                      <span style={{ font: 'var(--fw-bold) 10px/1.3 var(--font-ui)' }}>
                        {isNow ? '가장 적게 남는 날' : '가장 적게 남았던 날'}
                      </span>
                      <span style={{ font: 'var(--fw-bold) 13px/1.2 var(--font-num)', fontVariantNumeric: 'tabular-nums' }}>
                        {mNum}월 {lows.d}일 · {Math.round(lows.bal / 10000).toLocaleString()}만원
                      </span>
                    </span>
                    <span style={{
                      width: 0, height: 0,
                      borderLeft: '5px solid transparent', borderRight: '5px solid transparent',
                      borderTop: '5px solid #D92D20'
                    }} />
                  </span>
                </div>
                <div style={{ display: 'flex', justifyContent: 'space-between', font: 'var(--fw-regular) 10px/1 var(--font-num)', color: 'var(--text-muted)' }}>
                  <span>{mNum}.1</span><span>{mNum}.10</span><span>{mNum}.20</span><span>{mNum}.30</span>
                </div>
              </div>
            );
          })()}
        </Section>

        {/* 이번 달 큰 지출 예정 */}
        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 16, alignItems: 'stretch' }}>

          <div style={{ display: 'flex', flexDirection: 'column', gap: 20, padding: 28, border: '1px solid var(--line)', boxSizing: 'border-box' }}>
            <span style={{ display: 'flex', alignItems: 'baseline', gap: 10 }}>
              <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{isNow ? '이번 달 나갈 돈' : mName + ' 고정비'}</span>
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>{isNow ? '남은 4건' : '큰 지출 4건'}</span>
              <span style={{ font: '700 19px/1 var(--font-num)', color: 'var(--money-out)', fontVariantNumeric: 'tabular-nums' }}>{wonStr(outSum)}</span>
            </span>
            <div style={{ display: 'flex', flexDirection: 'column' }}>
              {outRows.map(([when, name, sub, amt, left], k) => (
                <span key={when + name} style={{
                  display: 'flex', alignItems: 'center', gap: 13, padding: '13px 0',
                  borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
                }}>
                  <span style={{ width: 58, display: 'flex', flexDirection: 'column', gap: 2 }}>
                    <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)', color: 'var(--text-title)' }}>{when}</span>
                    <span style={{ font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)' }}>{isNow ? left : '완료'}</span>
                  </span>
                  <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
                    <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{name}</span>
                    <span style={{ font: 'var(--fw-regular) 11px/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{sub}</span>
                  </span>
                  <span style={{
                    font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-num)', color: 'var(--text-title)',
                    fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap'
                  }}>-{wonStr(amt)}</span>
                </span>
              ))}
              <span style={{ borderTop: '1px solid var(--line)' }} />
            </div>
          </div>

          <div style={{ display: 'flex', flexDirection: 'column', gap: 20, padding: 28, border: '1px solid var(--line)', boxSizing: 'border-box' }}>
            <span style={{ display: 'flex', alignItems: 'baseline', gap: 10 }}>
              <span style={{ flex: 1, font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{isNow ? '들어올 돈' : mName + ' 정산 입금'}</span>
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>{isNow ? '정산 대기 4건' : '입금 4건'}</span>
              <span style={{ font: '700 19px/1 var(--font-num)', color: 'var(--money-in)', fontVariantNumeric: 'tabular-nums' }}>{wonStr(inSum)}</span>
            </span>
            <div style={{ display: 'flex', flexDirection: 'column' }}>
              {inRows.map(([when, who, sub, amt, late], k) => (
                <span key={who} style={{
                  display: 'flex', alignItems: 'center', gap: 13, padding: '13px 0',
                  borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
                }}>
                  <span style={{
                    width: 58, font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)',
                    color: late ? '#D92D20' : 'var(--text-title)'
                  }}>{when}</span>
                  <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 2 }}>
                    <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                      <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{who}</span>
                      {late ? <span style={{
                        padding: '2px 6px', border: '1px solid #D92D20',
                        font: 'var(--fw-bold) 10px/1.4 var(--font-ui)', color: '#D92D20'
                      }}>{late}</span> : null}
                    </span>
                    <span style={{ font: 'var(--fw-regular) 11px/1.3 var(--font-ui)', color: 'var(--text-muted)' }}>{sub}</span>
                  </span>
                  <span style={{
                    font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-num)', color: 'var(--money-in)',
                    fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap'
                  }}>+{wonStr(amt)}</span>
                </span>
              ))}
              <span style={{ borderTop: '1px solid var(--line)' }} />
            </div>
          </div>
        </div>

        {/* 무엇에 쓰나요 */}
        <Section title={isNow ? '무엇에 쓰나요' : mName + '에 무엇에 썼나요'}
          note={(isNow ? '월평균 ' : mName + ' ') + Math.round(costSum / 10000).toLocaleString() + '만원을 이렇게 썼어요. 작년 같은 달과 비교했어요.'}
          right={<MoreLink label="자세히 확인하기" onClick={onDetail} />}>
          <div style={{ display: 'flex', flexDirection: 'column' }}>
            {[
              ...costRows.map(c2 => [c2[0], c2[1], Math.round(c2[1] / costSum * 100), c2[2]])
            ].map(([name, amt, pct, yoy], k) => {
              const rising = yoy !== '0%';
              return (
                <span key={name} style={{
                  display: 'flex', alignItems: 'center', gap: 16, padding: '14px 0',
                  borderTop: '1px solid ' + (k ? 'var(--line-soft)' : 'var(--line)')
                }}>
                  <span style={{ width: 74, font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{name}</span>
                  <span style={{ flex: 1, minWidth: 0, height: 8, background: 'var(--ivory-100)' }}>
                    <span style={{ display: 'block', width: pct + '%', height: '100%', background: k ? 'var(--ink-300)' : 'var(--ink-900)' }} />
                  </span>
                  <span style={{ width: 34, textAlign: 'right', font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-num)', color: 'var(--text-muted)' }}>{pct}%</span>
                  <span style={{
                    width: 100, textAlign: 'right', whiteSpace: 'nowrap',
                    font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-num)', color: 'var(--text-title)', fontVariantNumeric: 'tabular-nums'
                  }}>{amt.toLocaleString()}원</span>
                  <span style={{
                    width: 74, textAlign: 'right', whiteSpace: 'nowrap',
                    font: 'var(--fw-' + (rising ? 'bold' : 'regular') + ') var(--fs-xs)/1 var(--font-ui)',
                    color: rising ? '#D92D20' : 'var(--text-muted)'
                  }}>{rising ? '작년 ' + yoy : '작년과 같음'}</span>
                </span>
              );
            })}
            <span style={{ borderTop: '1px solid var(--line)' }} />
          </div>
        </Section>

                </>) : null}

        {tab === '평소와 다른 점' ? (<>

        {/* 이상 변화 */}
        <div style={{ display: 'flex', alignItems: 'flex-start', gap: 34, paddingBottom: 26, borderBottom: '1px solid var(--line)' }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 10 }}>
            <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
              <span style={{ width: 5, height: 5, borderRadius: 3, background: 'var(--brand)' }} />
              <span style={{ font: 'var(--fw-bold) 12px/1 var(--font-ui)', color: 'var(--brand)', letterSpacing: '.04em' }}>평소와 다른 점</span>
            </span>
            <span style={{ font: '700 26px/1.5 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em', textWrap: 'pretty' }}>
              {notifications.list.data && !notifications.list.isError ? (notifications.list.data.unreadCount ? `새로 확인할 알림이 ${notifications.list.data.unreadCount}건 있어요.` : '새로 확인할 알림이 없어요.') : '가게의 변화 알림을 확인해 보세요.'}
            </span>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.75 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>
              알림이 만들어진 시점의 전후 값과 알림 기준을 보여드려요.
            </span>
          </span>
          {/* 이어지는 변화·한 번뿐인 일·이번 달 현금 영향 카드는 값을 주는 API 가 없어 늘 "미제공" 이었다 — 값이 없으면 두지 않는다. */}
        </div>

        <AlertCards key={notifications.scopeId} />
        </>) : null}
      </div>
    );
  };

  // FE-015 history now lives in features/simulation-history; no name-based fake save/recalculation.

  // FE-024 — authenticated public context/question APIs; session-only conversation.
  prototypeWindow.AiChat = PrototypeAiChat;

  prototypeWindow.MyPage = function MyPage({ onBack, onAlerts, onLogout, onAddBusiness }) {
    const connectionCache = useQueryClient();
    const [connection, setConnection] = React.useState(null);
    const [connectionNotice, setConnectionNotice] = React.useState('');
    const sessionToken = useSession(s => s.accessToken);
    const [tab, setTab] = React.useState('연결');
    const notificationSettings = useAlertPreferences({ alwaysEnableInApp: tab === '알림' });
    const changeConsent = (field) => {
      const saved = notificationSettings.query.data;
      if (!saved || !notificationSettings.inAppReady || notificationSettings.save.isPending) return;
      notificationSettings.save.mutate({ autoReevaluationEnabled: saved.autoReevaluationEnabled, [field]: !saved[field], inAppAlertEnabled: true });
    };
    const changeType = (type) => {
      const saved = notificationSettings.query.data;
      if (typeof saved?.typeSettings?.[type] !== 'boolean' || !notificationSettings.inAppReady || notificationSettings.save.isPending) return;
      notificationSettings.save.mutate({ autoReevaluationEnabled: saved.autoReevaluationEnabled, inAppAlertEnabled: true, typeSettings: { [type]: !saved.typeSettings[type] } });
    };
    /* AUTH-07 — 서버 응답과 무관하게 메모리 세션을 지우고 로그인 화면으로 보낸다 */
    const logout = useLogout();
    const doLogout = () => { if (!logout.isPending) logout.mutate(undefined, { onSettled: () => onLogout && onLogout() }); };
    /* 프로필은 로그인 응답의 user 다 (AUTH-02·03). 전화번호는 어느 계약도 주지 않으므로 표시하지 않는다 */
    const me = useSession(s => s.user);
    const ownerName = me?.nickname || '사장님';
    const ownerEmail = me?.email || '이메일 미등록';
    /*
     * FE-022 — 가게는 **앱 셸과 같은 store** 에서 온다. 여기서 자체 인덱스를 들면 셸에서
     * A 를 고르고 마이페이지에선 B 가 보인다 (BR-033). 선택 기준도 인덱스가 아니라
     * businessId 다 — 가게가 추가·삭제되면 인덱스는 다른 가게를 가리킨다.
     */
    const businesses = useBusinesses();
    const shops = businesses.data?.content;
    useRestoreSelectedBusiness(shops);
    const selectedId = useSelectedBusiness(s => s.businessId);
    const selectShop = useSelectedBusiness(s => s.select);
    const current = (shops || []).find(b => b.businessId === selectedId) || null;
    const manageConnection = (stage, sourceId) => {
      if (current && !businesses.isError && sessionToken) setConnection({ stage, sourceId, businessId: selectedId, userId: me?.userId, token: sessionToken });
    };
    const closeConnection = (notice) => {
      setConnection(null);
      setConnectionNotice(typeof notice === 'string' ? notice : '');
      void connectionCache.invalidateQueries({ queryKey: ['data-sources', me?.userId, selectedId] });
      void connectionCache.invalidateQueries({ queryKey: ['data-source', me?.userId, selectedId] });
    };
    React.useEffect(() => { setConnection(null); setConnectionNotice(''); }, [selectedId, me?.userId, sessionToken]);
    React.useEffect(() => {
      const clear = () => { setConnection(null); setConnectionNotice(''); };
      const business = useSelectedBusiness.subscribe((next, prev) => { if (next.businessId !== prev.businessId) clear(); });
      const session = useSession.subscribe((next, prev) => { if (next.user?.userId !== prev.user?.userId || !next.accessToken) clear(); });
      return () => { business(); session(); };
    }, []);
    /* 업종·최소 유지 잔액은 목록에 없다 — 선택한 사업장만 BIZ-02 로 읽는다 */
    const detail = useBusinessDetail(current ? selectedId : null);
    const industry = (INDUSTRY_LABELS.find(i => i.value === detail.data?.industry) || {}).label || null;
    const reserve = detail.data?.minimumReserveAmount;
    const [reserveEditing, setReserveEditing] = React.useState(null);
    const [reserveSaved, setReserveSaved] = React.useState(null);
    React.useEffect(() => { setReserveEditing(null); setReserveSaved(null); }, [selectedId, me?.userId]);
    /* FE-023 — 로그인 수단은 AUTH-11 이 준다. 재인증 값은 이 화면 state 에만 두고 어디에도 남기지 않는다 */
    const identities = useIdentities();
    const unlink = useUnlinkIdentity();
    const [unlinking, setUnlinking] = React.useState(null);
    const [password, setPassword] = React.useState('');
    const identityList = identities.data?.identities ?? [];
    const blocked = unlinkBlockedReason(identityList);
    const verification = verificationLabel(identities.data);
    const unlinkFailure = unlink.error ? authFailure(unlink.error) : null;
    /* FE-023 — 본인인증(AUTH-08·09)과 계정 연결(AUTH-10). 연결은 동의를 누른 뒤에만 부른다 */
    const verify = useIdentityVerification();
    const link = useLinkIdentity();
    const [verified, setVerified] = React.useState(null);
    const [consent, setConsent] = React.useState(false);
    /* SDK 실패 사유와 취소를 "잠시 후 다시"로 뭉개지 않는다 */
    const verifyFailure = verificationFailureMessage(verify.error);
    const linkFailure = link.error ? authFailure(link.error) : null;
    const closeVerify = () => { setVerified(null); setConsent(false); verify.reset(); link.reset(); };
    const startVerify = () => {
      if (verify.isPending) return;
      closeVerify();
      verify.mutate(undefined, { onSuccess: setVerified });
    };
    const closeUnlink = () => { setUnlinking(null); setPassword(''); unlink.reset(); };
    const submitUnlink = authIdentityId => {
      if (unlink.isPending || !password) return;
      unlink.mutate({ authIdentityId, password }, { onSuccess: closeUnlink });
    };
    const TABS = ['연결', '알림', '계정'];

    const Head = ({ title, note, right }) => (
      <span style={{ display: 'flex', alignItems: 'baseline', gap: 12 }}>
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 4 }}>
          <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{title}</span>
          {note ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span> : null}
        </span>
        {right}
      </span>
    );

    /** MVP 우선순위가 Medium 인 채널에 붙인다 (FR-ALERT-009) */
    const MediumBadge = () => (
      <span style={{
        flex: '0 0 auto', padding: '2px 6px', border: '1px solid var(--line-strong)',
        font: 'var(--fw-bold) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)'
      }}>Medium</span>
    );

    /**
     * `disabled` 면 버튼을 누를 수 없고 `reason` 을 함께 보여준다.
     * 사유 없이 비활성만 하면 "왜 안 되는지"를 화면에서 알 수 없다 (프로토타입 계약 §10).
     */
    const Line = ({ icon, label, note, value, tone, action, onAction, disabled, reason, badge }) => (
      <span style={{ display: 'flex', flexDirection: 'column', gap: 6, padding: '15px 2px', borderTop: '1px solid var(--line-soft)' }}>
        <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
          {icon ? <span style={{ display: 'inline-flex', flex: '0 0 auto', color: 'var(--text-muted)' }}>{prototypeWindow.lineIcon(icon, 17)}</span> : null}
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
            <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.35 var(--font-ui)', color: 'var(--text-title)' }}>{label}</span>
            {note ? <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span> : null}
          </span>
          {badge ? <MediumBadge /> : null}
          {value ? (
            <span style={{
              font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', whiteSpace: 'nowrap',
              color: tone === 'ok' ? 'var(--money-in)' : tone === 'warn' ? 'var(--brand)' : 'var(--text-muted)'
            }}>{value}</span>
          ) : null}
          {action ? (
            <button type="button" onClick={onAction} disabled={!!disabled} style={{
              all: 'unset', cursor: disabled ? 'not-allowed' : 'pointer', flex: '0 0 auto', padding: '6px 11px',
              border: '1px solid var(--line-strong)', opacity: disabled ? 0.45 : 1,
              font: 'var(--fw-bold) 11px/1.4 var(--font-ui)', color: 'var(--text-body)'
            }}>{action}</button>
          ) : null}
        </span>
        {reason ? (
          <span style={{ paddingLeft: icon ? 29 : 0, font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
            {reason}
          </span>
        ) : null}
      </span>
    );

    /* 앱 수신 활성화 확인 후 유형·재평가 선택만 편집한다. */
    const Toggle = ({ label, note, reason, badge, field, type }) => {
      const saved = notificationSettings.query.data;
      const supported = !!field || typeof saved?.typeSettings?.[type] === 'boolean';
      const checked = field ? !!saved?.[field] : saved?.typeSettings?.[type] === true;
      const enabled = supported && notificationSettings.inAppReady && !notificationSettings.save.isPending;
      return (
      <span style={{ display: 'flex', flexDirection: 'column', gap: 6, padding: '15px 2px', borderTop: '1px solid var(--line-soft)' }}>
        <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
            <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.35 var(--font-ui)', color: 'var(--text-title)' }}>{label}</span>
            {note ? <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{note}</span> : null}
          </span>
          {badge ? <MediumBadge /> : null}
          {/* 상태를 단정하지 않는다 — 비활성 토글이 "꺼짐"으로 읽히면 알림이 꺼진 줄 안다 */}
          <button type="button" role="switch" aria-checked={checked} aria-label={label} disabled={!enabled} onClick={() => field ? changeConsent(field) : changeType(type)} style={{
            all: 'unset', cursor: enabled ? 'pointer' : 'not-allowed', flex: '0 0 auto', opacity: enabled ? 1 : 0.45,
            width: 42, height: 24, borderRadius: 12, boxSizing: 'border-box', padding: 3,
            background: checked ? 'var(--brand)' : 'var(--line-strong)',
            display: 'inline-flex', alignItems: 'center', justifyContent: checked ? 'flex-end' : 'flex-start'
          }}>
            <span style={{ width: 18, height: 18, borderRadius: 9, background: 'var(--white)' }} />
          </button>
        </span>
        {reason ? (
          <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>{reason}</span>
        ) : null}
      </span>
    );
    };

    return (
      connection && current && !businesses.isError && connection.businessId === selectedId && connection.userId === me?.userId && connection.token === sessionToken
      ? <prototypeWindow.ConnectScreen live stage={connection.stage} manage={{ sourceId: connection.sourceId, onClose: closeConnection }} onNext={closeConnection} />
      : <prototypeWindow.Page gap={26} bodyStyle={{ paddingTop: 26 }} header={<>
        <prototypeWindow.Wordmark size={26} />
        <span style={{ flex: 1 }} />
        <button type="button" onClick={onBack} style={{
          all: 'unset', cursor: 'pointer', font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)'
        }}>대시보드로</button>
        <button type="button" onClick={doLogout} disabled={logout.isPending} style={{
          all: 'unset', cursor: 'pointer', marginLeft: 18, padding: '6px 11px', border: '1px solid var(--line-strong)',
          font: 'var(--fw-bold) 11px/1.4 var(--font-ui)', color: 'var(--text-body)', opacity: logout.isPending ? .6 : 1
        }}>{logout.isPending ? '나가는 중…' : '로그아웃'}</button>
      </>}>

        {/* 사장님 · 가게 고르기 */}
        <div style={{ display: 'flex', alignItems: 'center', gap: 26, paddingBottom: 24, borderBottom: '1px solid var(--line)' }}>
          <span style={{
            width: 56, height: 56, flex: '0 0 auto', borderRadius: 28,
            display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
            background: 'var(--ink-900)', color: 'var(--white)',
            font: "400 22px/1 'Song Myung', var(--font-serif)"
          }}>{ownerName.slice(0, 1)}</span>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 5 }}>
            <span style={{ font: '700 24px/1.3 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em' }}>{ownerName} 사장님</span>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
              {ownerEmail}
            </span>
          </span>

          <span style={{ flex: '0 0 auto', display: 'flex', flexDirection: 'column', gap: 7, alignItems: 'flex-end' }}>
            <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>지금 보고 있는 가게</span>
            {businesses.isError ? (
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                가게 정보를 불러오지 못했어요
              </span>
            ) : (shops || []).length === 0 ? (
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                {businesses.isPending ? '불러오는 중이에요' : '등록한 가게가 아직 없어요'}
              </span>
            ) : (
              <span role="group" aria-label="지금 보고 있는 가게" style={{ display: 'flex', background: 'var(--ivory-100)', padding: 3 }}>
                {(shops || []).map(b => {
                  const on = b.businessId === selectedId;
                  return (
                    <button type="button" key={b.businessId} aria-pressed={on}
                      onClick={() => selectShop(b.businessId)} style={{
                        all: 'unset', cursor: 'pointer', padding: '9px 18px',
                        background: on ? 'var(--ink-900)' : 'transparent',
                        color: on ? 'var(--white)' : 'var(--text-muted)',
                        font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)',
                        transition: 'background .16s, color .16s'
                      }}>{b.name}</button>
                  );
                })}
              </span>
            )}
            {industry ? (
              <span style={{ font: 'var(--fw-regular) 11px/1 var(--font-ui)', color: 'var(--text-muted)' }}>{industry}</span>
            ) : null}
          </span>
        </div>

        {/* 탭 */}
        <div style={{ display: 'flex', gap: 30 }}>
          {TABS.map(t => {
            const on = tab === t;
            return (
              <button type="button" className="diag-tab" key={t} onClick={() => setTab(t)} style={{
                all: 'unset', cursor: 'pointer', position: 'relative', padding: '0 0 12px',
                font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)',
                color: on ? 'var(--brand)' : 'var(--text-muted)', transition: 'color .22s'
              }}>
                {t}
                <span style={{
                  position: 'absolute', left: 0, right: 0, bottom: 0, height: 2, background: 'var(--brand)',
                  transformOrigin: 'left center', transform: on ? 'scaleX(1)' : 'scaleX(0)', opacity: on ? 1 : 0,
                  transition: 'transform .32s cubic-bezier(.2,.8,.2,1), opacity .24s'
                }} />
              </button>
            );
          })}
        </div>

        {tab === '연결' ? (
          <div key="conn" style={{
            display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 44, alignItems: 'start',
            animation: 'lfRise .28s cubic-bezier(.22,.8,.2,1) both'
          }}>
            <span style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Head title="카드 단말기" />
              <span role="group" aria-label="카드 단말기" style={{ display: 'flex', flexDirection: 'column' }}>
                <DataSourceGroup businessId={current && !businesses.isError ? selectedId : null} group="sales" renderLine={props => <Line {...props} />} />
                <span style={{ borderTop: '1px solid var(--line)' }} />
              </span>
              <Head title="보유 카드" note="승인·청구는 현금 출금이나 정산 매출이 아니에요." />
              <span role="group" aria-label="보유 카드" style={{ display: 'flex', flexDirection: 'column' }}>
                {connectionNotice ? <span role="status">{connectionNotice}</span> : null}
                <DataSourceGroup businessId={current && !businesses.isError ? selectedId : null} group="held-cards" renderLine={props => <Line {...props} />} onManage={manageConnection} />
              </span>
            </span>

            <span style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Head title="계좌" note="잔액과 입출금 내역만 읽어요. 돈을 옮기는 권한은 없어요."
                right={<Button variant="secondary" size="sm" disabled={!current || businesses.isError || !sessionToken} onClick={() => manageConnection('bank')}>계좌 추가</Button>} />
              <span role="group" aria-label="계좌" style={{ display: 'flex', flexDirection: 'column' }}>
                <DataSourceGroup businessId={current && !businesses.isError ? selectedId : null} group="accounts" renderLine={props => <Line {...props} />} onManage={manageConnection} />
                <span style={{ borderTop: '1px solid var(--line)' }} />
              </span>
            </span>

            <span style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Head title="로그인 수단" note="한 계정에 여러 방법으로 들어올 수 있어요." />
              {/* 같은 화면의 계좌·카드 구획에도 '해제'가 있다 — 스크린리더가 어느 목록인지 알 수 있게 이름을 준다 */}
              <span role="group" aria-label="로그인 수단" style={{ display: 'flex', flexDirection: 'column' }}>
                {identities.isPending ? (
                  <Line icon="people" label="불러오는 중이에요" />
                ) : identities.isError ? (
                  <Line icon="people" label="로그인 수단을 불러오지 못했어요" note="잠시 후 다시 시도해 주세요." />
                ) : null}

                {identityList.map(item => (
                  <React.Fragment key={item.authIdentityId}>
                    <Line
                      icon={item.provider === 'LOCAL' ? 'money' : 'people'}
                      label={PROVIDER_LABELS[item.provider] || item.provider}
                      /* 마스킹된 값을 그대로 쓴다 — 원문을 화면에서 복원하지 않는다 (NFR-008) */
                      note={item.maskedIdentifier}
                      value="연결됨" tone="ok"
                      action={unlinking === item.authIdentityId ? '취소' : '해제'}
                      onAction={() => unlinking === item.authIdentityId ? closeUnlink() : (closeUnlink(), setUnlinking(item.authIdentityId))} />
                    {unlinking === item.authIdentityId ? (
                      <span style={{ display: 'flex', flexDirection: 'column', gap: 8, padding: '4px 2px 14px' }}>
                        <span style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                          {blocked || '본인 확인을 위해 현재 비밀번호를 입력해 주세요.'}
                        </span>
                        {blocked ? null : (
                          <span style={{ display: 'flex', alignItems: 'flex-end', gap: 8 }}>
                            <Input label="현재 비밀번호" type="password" autoComplete="current-password" size="sm"
                              wrapStyle={{ flex: 1, minWidth: 0 }}
                              value={password} onChange={e => setPassword(e.target.value)}
                              onKeyDown={e => { if (e.key === 'Enter') { e.preventDefault(); submitUnlink(item.authIdentityId); } }} />
                            {/* 같은 목록에 다른 줄의 '해제'가 있다 — 보이는 글자는 그대로 두고 이름만 구분한다 */}
                            <Button variant="primary" size="sm" disabled={unlink.isPending || !password}
                              aria-label={(PROVIDER_LABELS[item.provider] || item.provider) + ' 해제 확인'}
                              onClick={() => submitUnlink(item.authIdentityId)}>
                              {unlink.isPending ? '해제하는 중…' : '해제'}
                            </Button>
                          </span>
                        )}
                        {unlinkFailure && (unlinkFailure.message || unlinkFailure.fields.password) ? (
                          <span role="alert" style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--danger-text)' }}>
                            {unlinkFailure.fields.password || unlinkFailure.message}
                          </span>
                        ) : null}
                      </span>
                    ) : null}
                  </React.Fragment>
                ))}

                {/*
                  아직 연결하지 않은 제공자. 여기에 '연결' 버튼을 두지 않는다 — AUTH-10 은
                  제공자를 골라 붙이는 게 아니라 CI 가 같은 계정을 합치는 것이다. 시작점은
                  아래 '본인인증' 하나이고, 합칠 대상은 서버가 CI 로 찾는다 (FR-AUTH-009).
                */}
                {identities.isSuccess ? ['KAKAO'].filter(p => !identityList.some(i => i.provider === p)).map(p => (
                  <span key={p} style={{ opacity: 0.55 }}>
                    <Line icon="people" label={PROVIDER_LABELS[p]}
                      note="이 방법으로 만든 계정이 따로 있다면, 본인인증으로 합칠 수 있어요." />
                  </span>
                )) : null}

                {identities.isSuccess ? (
                  <Line icon="lock" label="본인인증으로 계정 합치기"
                    note="휴대폰 본인인증을 하면 같은 사람이 만든 다른 계정을 찾아드려요."
                    action={verify.isPending ? '인증하는 중…' : '본인인증'}
                    onAction={startVerify} />
                ) : null}

                {verifyFailure ? (
                  <span role="alert" style={{ padding: '4px 2px 12px', font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--danger-text)' }}>
                    {verifyFailure}
                  </span>
                ) : null}

                {/* 인증을 마쳤지만 합칠 계정이 없는 경우. 실패가 아니다 */}
                {verified && !verified.linkable ? (
                  <span style={{ padding: '4px 2px 12px', font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                    본인인증을 마쳤어요. 합칠 다른 계정은 없었어요.
                  </span>
                ) : null}

                {/*
                  CI 가 같은 계정을 찾았다. **동의를 미리 켜두지 않는다** — 계정 병합은
                  되돌리기 어렵고, 계약도 consent 없이는 422 로 거절한다 (FR-AUTH-009).
                */}
                {verified && verified.linkable && verified.linkCandidate ? (
                  <span style={{ display: 'flex', flexDirection: 'column', gap: 10, padding: '12px 2px 14px' }}>
                    <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.35 var(--font-ui)', color: 'var(--text-title)' }}>
                      같은 분이 만든 계정을 찾았어요
                    </span>
                    <span style={{ font: 'var(--fw-regular) 11px/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                      {verified.linkCandidate.maskedEmail || '이메일 미등록'} · {(verified.linkCandidate.providers || []).map(p => PROVIDER_LABELS[p] || p).join('·')}
                      <br />합치면 두 계정의 로그인 수단을 모두 쓸 수 있어요. 되돌릴 수 없어요.
                    </span>
                    <button type="button" onClick={() => setConsent(v => !v)} style={{
                      all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 8, padding: '2px 0'
                    }}>
                      <span style={{
                        width: 16, height: 16, flex: '0 0 auto', borderRadius: 2, display: 'flex', alignItems: 'center', justifyContent: 'center',
                        background: consent ? 'var(--ink-900)' : 'var(--white)', border: '1px solid ' + (consent ? 'var(--ink-900)' : 'var(--line-strong)'),
                        color: 'var(--white)', font: 'var(--fw-bold) 9px/1 var(--font-ui)'
                      }}>{consent ? '✓' : ''}</span>
                      <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-body)' }}>
                        두 계정을 하나로 합치는 데 동의해요. <span style={{ color: 'var(--text-muted)' }}>(필수)</span>
                      </span>
                    </button>
                    <span style={{ display: 'flex', gap: 8 }}>
                      <Button variant="primary" size="sm" disabled={!consent || link.isPending}
                        onClick={() => link.mutate(
                          { identityVerificationId: verified.identityVerificationId, targetUserId: verified.linkCandidate.userId },
                          { onSuccess: closeVerify })}>
                        {link.isPending ? '합치는 중…' : '계정 합치기'}
                      </Button>
                      <Button variant="ghost" size="sm" onClick={closeVerify}>나중에 할게요</Button>
                    </span>
                    {linkFailure && linkFailure.message ? (
                      <span role="alert" style={{ font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--danger-text)' }}>
                        {linkFailure.message}
                      </span>
                    ) : null}
                  </span>
                ) : null}
                <span style={{ borderTop: '1px solid var(--line)' }} />
              </span>
            </span>

            <span style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Head title="지키고 싶은 잔액" note="이 금액보다 내려가면 알려드려요." />
              <span style={{ display: 'flex', flexDirection: 'column' }}>
                {/* BIZ-02 ETag를 다시 읽은 뒤 BIZ-03으로 수정한다. 서버 성공 전 표시값은 유지한다. */}
                <Line icon="money" label="최소 유지 잔액" note="시뮬레이션 기준선으로도 쓰여요"
                  value={typeof reserve === 'number' ? reserve.toLocaleString('ko-KR') + '원' : null}
                  action="바꾸기" disabled={!current || !detail.isSuccess || detail.isError || reserveEditing === selectedId}
                  onAction={() => { setReserveSaved(null); setReserveEditing(selectedId); }} />
                {current && reserveEditing === selectedId ? <BusinessReserveEditor key={me?.userId + ':' + selectedId}
                  businessId={selectedId} onCancel={() => setReserveEditing(null)}
                  onSaved={() => { setReserveEditing(null); setReserveSaved(selectedId); }} /> : null}
                {current && reserveSaved === selectedId ? <span role="status" style={{ color: 'var(--text-muted)', font: 'var(--fw-regular) 11px/1.6 var(--font-ui)' }}>저장했어요. 다음 시뮬레이션과 재평가부터 반영돼요.</span> : null}
                {/* AUTH-11 은 인증 여부만 준다 — 인증 일시는 계약에 없으므로 날짜를 지어내지 않는다 */}
                <Line icon="lock" label="본인인증" note={verification.note} value={verification.value} tone={verification.tone} />
                <span style={{ borderTop: '1px solid var(--line)' }} />
              </span>
            </span>
          </div>
        ) : tab === '알림' ? (
          <div key="alert" style={{
            width: '100%', maxWidth: 760, marginInline: 'auto',
            animation: 'lfRise .28s cubic-bezier(.22,.8,.2,1) both'
          }}>
            <span style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Head title="어떤 걸 알려드릴까요"
                right={<button type="button" onClick={onAlerts} style={{
                  all: 'unset', cursor: 'pointer', font: 'var(--fw-bold) 11px/1 var(--font-ui)', color: 'var(--brand)'
                }}>지금 알림 보기 ›</button>} />
              <p style={{ margin: 0, font: 'var(--fw-regular) var(--fs-sm)/1.7 var(--font-ui)', color: 'var(--text-muted)' }}>
                선택한 알림은 앞서가게 화면에서 확인할 수 있어요.
              </p>
              {/* ALT-05·06 — 실제 조회/저장 상태 */}
              <span style={{ display: 'flex', flexDirection: 'column' }}>
                <span role={notificationSettings.query.isError || notificationSettings.save.isError ? 'alert' : 'status'} style={{ padding: '0 2px 4px', font: 'var(--fw-regular) 11px/1.5 var(--font-ui)', color: 'var(--text-muted)' }}>
                  {!notificationSettings.enabled ? '로그인 후 가게를 선택해 주세요.' : notificationSettings.query.isPending ? '알림 설정을 불러오는 중이에요.' : notificationSettings.query.isError ? '알림 설정을 불러오지 못했어요.' : notificationSettings.save.isPending ? '알림 설정을 저장하는 중이에요.' : notificationSettings.save.isError ? '알림 설정을 저장하지 못했어요. 다시 시도해 주세요.' : !notificationSettings.inAppReady ? '앱에서 알림을 받을 수 있도록 준비하고 있어요.' : notificationSettings.save.isSuccess ? '저장했어요. 다음 알림부터 적용돼요.' : '알림 종류별로 켜고 끌 수 있어요.'}
                  {notificationSettings.query.isError && <button type="button" onClick={() => notificationSettings.query.refetch()}>다시 시도</button>}
                  {notificationSettings.save.isError && !notificationSettings.inAppReady && <button type="button" onClick={notificationSettings.activateInApp} disabled={notificationSettings.query.isFetching}>다시 시도</button>}
                </span>
                {ALERT_TYPE_OPTIONS.map(([type,label]) => <Toggle key={type} type={type} label={label} />)}
                <Toggle label="활성 계획 재평가 알림" note="재평가로 위험이 커졌을 때 받는 알림 · 자동 계산 중단 설정은 아니에요" field="autoReevaluationEnabled" />
                <span style={{ borderTop: '1px solid var(--line)' }} />
              </span>
            </span>
          </div>
        ) : (
          <div key="acc" style={{
            display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 44, alignItems: 'start',
            animation: 'lfRise .28s cubic-bezier(.22,.8,.2,1) both'
          }}>
            <span style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Head title="내 자료" note="앞서가게에 모인 거래 기록이에요." />
              <span style={{ display: 'flex', flexDirection: 'column' }}>
                {/* 거래 건수·기간·마지막 로그인은 어느 계약도 주지 않는다 — 숫자를 지어내지 않는다 */}
                <Line icon="chart" label="쌓인 거래" note="아직 받아온 거래가 없어요" />
                <Line icon="lock" label="AI에게 보내는 자료" note="계좌번호 없이 요약만 보내요" value="요약만" tone="ok" />
                <span style={{ borderTop: '1px solid var(--line)' }} />
              </span>
              <span style={{ display: 'flex', gap: 8, paddingTop: 4 }}>
                <Button variant="secondary" size="lg" onClick={doLogout} disabled={logout.isPending}>로그아웃</Button>
                <button type="button" style={{
                  all: 'unset', cursor: 'pointer', padding: '11px 18px', border: '1px solid var(--line)',
                  font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)', color: '#D92D20'
                }}>계정 지우기</button>
              </span>
            </span>

            <span style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <Head title="내 가게" note="가게마다 따로 분석해드려요."
                right={<Button variant="secondary" size="sm" disabled={!onAddBusiness} onClick={onAddBusiness}>가게 추가</Button>} />
              {/* 주소는 BusinessSummary 에 없다 — 이름과 역할만 보여준다 (BIZ-04) */}
              <span role="group" aria-label="내 가게" style={{ display: 'flex', flexDirection: 'column' }}>
                {businesses.isError ? (
                  <Line icon="store" label="가게 정보를 불러오지 못했어요" note="잠시 후 다시 시도해 주세요." />
                ) : businesses.isPending ? (
                  <Line icon="store" label="불러오는 중이에요" />
                ) : (shops || []).length === 0 ? (
                  <Line icon="store" label="등록한 가게가 아직 없어요" note="가게를 등록하면 여기에 보여요." />
                ) : (shops || []).map(b => {
                  const on = b.businessId === selectedId;
                  return (
                    <Line key={b.businessId} icon="store" label={b.name} note={roleLabel(b.role)}
                      value={on ? '보는 중' : null} tone={on ? 'ok' : null}
                      action={on ? null : '이 가게 보기'} onAction={() => selectShop(b.businessId)} />
                  );
                })}
                <span style={{ borderTop: '1px solid var(--line)' }} />
              </span>

              <span style={{ display: 'flex', flexDirection: 'column', gap: 12, paddingTop: 14 }}>
                <Head title="내 권한" />
                {/* 멤버 목록 계약이 없다 — 로그인한 본인만 자기 역할로 보여준다 */}
                <span style={{ display: 'flex', flexDirection: 'column' }}>
                  <Line icon="people" label={ownerName} note={current ? roleLabel(current.role) : null} value="나" />
                  <span style={{ borderTop: '1px solid var(--line)' }} />
                </span>
              </span>
            </span>
          </div>
        )}
      </prototypeWindow.Page>
    );
  };

  prototypeWindow.Dashboard = function Dashboard({ onCreate, onScenario, applied }) {
    const d = prototypeWindow.LF_DATA;
    const has = !!applied;
    /* 달별 계획 — 양옆 화살표로 넘겨봅니다 */
    const PLAN_MONTHS = [
      { m: '1월', bal: 1000, plans: [] },
      { m: '2월', bal: 1080, plans: [['가격 인상', '+76만원']] },
      { m: '3월', bal: 1110, plans: [] },
      { m: '4월', bal: 1150, plans: [['광고비 집행', '-100만원'], ['신규 고객 유입', '+180만원']] },
      { m: '5월', bal: 1120, plans: [] },
      { m: '6월', bal: 1220, plans: [['신메뉴 출시', '-80만원']] },
      { m: '7월', bal: 1140, plans: [] },
      { m: '8월', bal: 1230, plans: [['대출 상환', '-300만원']] },
      { m: '9월', bal: 930, plans: [] },
      { m: '10월', bal: 1010, plans: [] },
      { m: '11월', bal: 770, plans: [['직원 1명 채용', '-280만원']] },
      { m: '12월', bal: 620, plans: [['그라인더 교체', '-500만원'], ['연말 매출 증가', '+240만원']] }
    ];
    /* 계획을 알림처럼 시간 순으로 늘어놓습니다 */
    const PLAN_EVENTS = PLAN_MONTHS.flatMap(p => p.plans.map(([t, v]) => ({ m: p.m, t, v, bal: p.bal })));
    const [mi, setMi] = React.useState(10);
    const [auto, setAuto] = React.useState(true);
    React.useEffect(() => {
      if (!auto) return;
      const t = setInterval(() => setMi(v => (v + 1) % 12), 2600);
      return () => clearInterval(t);
    }, [auto]);
    const pm = PLAN_MONTHS[mi];

    return (
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 34 }}>

        {/* 한 줄 결론 */}
        <div className="prototype-dashboard-columns" style={{ display: 'flex', alignItems: 'flex-start', gap: 64 }}>
          <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 10 }}>
            <span style={{ display: 'flex', alignItems: 'center', gap: 7 }}>
              <span style={{ width: 5, height: 5, borderRadius: 3, background: 'var(--brand)' }} />
              <span style={{ font: 'var(--fw-bold) 12px/1 var(--font-ui)', color: 'var(--brand)', letterSpacing: '.04em' }}>
                {has ? prototypeWindow.withParticle(prototypeWindow.ACTIVE_PLAN, ['을', '를']) + ' 적용했을 때' : '지금 흐름 그대로 갔을 때'}
              </span>
            </span>
            <span style={{ font: '700 26px/1.5 var(--font-ui)', color: 'var(--text-title)', letterSpacing: '-.01em', textWrap: 'pretty' }}>
              {has
                ? '앞으로 1년, 돈이 모자라는 달 없이 버틸 수 있어요.'
                : '앞으로 1년 중 2개월은 통장이 마이너스로 내려가요.'}
            </span>
            <span style={{ font: 'var(--fw-regular) var(--fs-sm)/1.75 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>
              {has
                ? (function () { const st = prototypeWindow.activePlanStats(); return '가장 적게 남는 달에도 ' + st.low.toLocaleString() + '만원이 남아요. 지금 그대로 두는 것보다 ' + (st.end - 1160).toLocaleString() + '만원 나아요.'; })()
                : '내년 1월과 2월이 문제예요. 매출은 줄고 고정비는 그대로라 1월 26일에 124만원이 부족해집니다.'}
            </span>
            {has ? (
              <span style={{ display: 'flex', gap: 8, paddingTop: 6, justifyContent: 'flex-end' }}>
                <Button variant="secondary" size="lg" onClick={onScenario}>계획 수정하기</Button>
                <Button variant="primary" size="lg" trailing="›" onClick={onCreate}>다른 계획 만들기</Button>
              </span>
            ) : null}
            {has ? <PrototypeDashboardInsights /> : null}

          </span>
          {has ? (
            <span className="prototype-dashboard-schedule" style={{ flex: '0 0 auto', width: 336, display: 'flex', flexDirection: 'column', gap: 14 }}>
              <span style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <span style={{ width: 5, height: 5, borderRadius: 3, background: 'var(--brand)', flex: '0 0 auto' }} />
                <span style={{ font: 'var(--fw-bold) 12px/1 var(--font-ui)', color: 'var(--brand)', letterSpacing: '.04em', whiteSpace: 'nowrap' }}>맞춤 계획 일정</span>
                <span style={{ flex: 1, height: 1, background: 'var(--line)' }} />
                <span style={{ font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)' }}>{PLAN_EVENTS.length}건</span>
              </span>

              {/* 알림처럼 위에서 아래로 흐르는 일정 */}
              <span style={{ display: 'flex', flexDirection: 'column', flex: 1, minHeight: 0, maxHeight: 464, overflowY: 'auto', overflowX: 'hidden', paddingRight: 6 }}>
                {PLAN_EVENTS.map((e, k) => {
                  const next = k === 0;
                  const plus = e.v.startsWith('+');
                  return (
                    <span key={e.m + e.t} style={{ display: 'flex', gap: 12 }}>
                      <span style={{ width: 10, flex: '0 0 auto', display: 'flex', flexDirection: 'column', alignItems: 'center' }}>
                        <span style={{
                          width: next ? 10 : 6, height: next ? 10 : 6, marginTop: next ? 6 : 8, borderRadius: 6, flex: '0 0 auto',
                          background: next ? 'var(--brand)' : 'var(--ink-300)'
                        }} />
                        {k < PLAN_EVENTS.length - 1 ? (
                          <span style={{ width: 1, flex: 1, minHeight: 26, background: 'var(--line)' }} />
                        ) : null}
                      </span>
                      <span style={{
                        flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3,
                        paddingBottom: k < PLAN_EVENTS.length - 1 ? 16 : 0
                      }}>
                        <span style={{ display: 'flex', alignItems: 'baseline', gap: 8 }}>
                          <span style={{
                            font: 'var(--fw-bold) 11px/1.3 var(--font-num)',
                            color: next ? 'var(--brand)' : 'var(--text-muted)'
                          }}>{e.m}</span>
                          {next ? (
                            <span style={{ font: 'var(--fw-bold) 10px/1.3 var(--font-ui)', color: 'var(--brand)' }}>다음 일정</span>
                          ) : null}
                        </span>
                        <span style={{ display: 'flex', alignItems: 'baseline', gap: 10 }}>
                          <span style={{
                            flex: 1, minWidth: 0, font: 'var(--fw-bold) var(--fs-sm)/1.4 var(--font-ui)',
                            color: next ? 'var(--text-title)' : 'var(--text-body)'
                          }}>{e.t}</span>
                          <span style={{
                            font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-num)', whiteSpace: 'nowrap',
                            fontVariantNumeric: 'tabular-nums',
                            color: plus ? '#0E7A50' : '#D92D20'
                          }}>{e.v}</span>
                        </span>
                        <span style={{ font: 'var(--fw-regular) 10px/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>
                          그 달 남는 돈 {e.bal.toLocaleString()}만원
                        </span>
                      </span>
                    </span>
                  );
                })}
              </span>

            </span>
          ) : (
            <span style={{ flex: '0 0 auto', display: 'flex', flexDirection: 'column', gap: 12, width: 260 }}>
              {[
                ['가장 적은 잔액', '-1,240,000원', '#D92D20'],
                ['돈이 모자라는 달', '2개월', '#D92D20']
              ].map(([k, v, c]) => (
                <span key={k} style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>{k}</span>
                  <span style={{ font: '700 26px/1.15 var(--font-num)', color: c, fontVariantNumeric: 'tabular-nums' }}>{v}</span>
                </span>
              ))}
            </span>
          )}
        </div>

        {/* 지난 1년 실적 — 계획이 없을 때만 */}
        {has ? null : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <span style={{ display: 'flex', alignItems: 'baseline', gap: 12 }}>
            <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 3 }}>
              <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>지난 1년, 실제로 남은 돈</span>
              <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-muted)' }}>
                {has ? '예측이 아니라 실제 기록이에요. 아래 계획은 이 흐름을 바탕으로 계산했어요.' : '예측이 아니라 실제 기록이에요. 이 흐름이 그대로 이어진다고 보고 계산했어요.'}
              </span>
            </span>
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>단위: 만원</span>
          </span>
          <LineChart height={200} unit="만원" labels={d.months}
            series={[{ name: '실제 남은 돈', color: 'var(--ink-900)', values: d.baselineM }]} />
        </div>
        )}


        {/* 다음 행동 — 계획이 없을 때만 아래에 둡니다 */}
        {has ? null : (
          <div style={{ display: 'flex', alignItems: 'center', gap: 20, paddingTop: 4 }}>
            <span style={{ flex: 1, minWidth: 0, font: 'var(--fw-regular) var(--fs-sm)/1.7 var(--font-ui)', color: 'var(--text-muted)', textWrap: 'pretty' }}>
              채용·장비 구입 같은 계획을 넣으면 1년이 어떻게 달라지는지 미리 볼 수 있어요.
            </span>
            <Button variant="primary" size="lg" trailing="›" onClick={onCreate}>계획 만들어보기</Button>
          </div>
        )}
      </div>
    );
  };
})();

