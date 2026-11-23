// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { useAlerts } from '@/features/alerts'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
import { INDUSTRY_LABELS, useBusinessDetail, useBusinesses, useRestoreSelectedBusiness, useSelectedBusiness } from '@/features/business'
const LFASSET = A;

/* FE-002 — 업종 픽셀아트 에셋이 없다(public/assets/images 는 전부 카드용이다).
   Jira 예외 조건대로 공통 사업장 아이콘을 쓰고 업종은 한글 라벨로 식별시킨다.
   없는 파일을 참조해 깨진 이미지를 내보내지 않는다. */
const industryLabel = industry =>
  (INDUSTRY_LABELS.find(i => i.value === industry) || {}).label || null;
prototypeWindow.pxIcon = (name, size = 16) => (
  <img src={A('icon-' + name + '.png')} width={size} height={size} alt="" style={{ imageRendering: 'pixelated' }} />
);

prototypeWindow.Shell = function Shell({ step, onStep, bubble, children, steps = true, column = false, kpis, onAlerts, onMypage, nav, onNav, account = true, subnav, subValue, onSub }) {
  const { Topbar, KpiChip, StepBar, SpeechBubble } = DS;
  const D = prototypeWindow.LF_DATA;
  /* FE-002 — 셸이 보여주는 가게는 로그인한 계정의 것이다 (BIZ-04 · FR-AUTH-005) */
  const businesses = useBusinesses();
  const shops = businesses.data?.content;
  useRestoreSelectedBusiness(shops);
  const selectedId = useSelectedBusiness(s => s.businessId);
  const select = useSelectedBusiness(s => s.select);
  const current = (shops || []).find(b => b.businessId === selectedId) || null;
  /* 업종은 목록(BusinessSummary)에 없다 — 선택한 사업장만 BIZ-02 로 읽는다 */
  const detail = useBusinessDetail(current ? selectedId : null);
  const currentIndustry = industryLabel(detail.data?.industry);
  const [shopOpen, setShopOpen] = React.useState(false);
  const [alertOpen, setAlertOpen] = React.useState(false);
  const alerts = useAlerts();
  const unread = alerts.list.isError ? 0 : alerts.list.data?.unreadCount ?? 0;
  return (
    /* FE-002 — 셸은 고정 폭을 갖지 않는다. 본문의 좁은 화면 처리는 FE-018 범위다 */
    <div className="prototype-shell" style={{ width: '100%', minHeight: 'var(--app-h, 100vh)', background: 'var(--bg-app)', boxSizing: 'border-box', display: 'flex', flexDirection: 'column' }}>
      <Topbar
        logo={<prototypeWindow.Wordmark size={26} />}
        center={nav ? <span className="prototype-primary-nav" style={{ display: 'flex', alignItems: 'center', gap: 36 }}>
          {/* AI에게 물어보기는 메뉴가 아니라 오른쪽 아래 떠다니는 챗봇이다 (Spec 2026-09-27-chat-launcher-and-sim-autopilot 2) */}
          {[['내 가게 진단', 'diagnose'], ['시뮬레이션 대시보드', 'sim']].map(([label, key]) => {
            const on = nav === key;
            return (
              <button type="button" key={key} aria-current={on ? 'page' : undefined} onClick={() => onNav && onNav(key)} style={{
                all: 'unset', cursor: 'pointer', position: 'relative', padding: '3px 0',
                font: 'var(--fw-bold) var(--fs-body)/1.4 var(--font-ui)',
                color: on ? 'var(--brand)' : 'var(--text-muted)'
              }}>{label}</button>
            );
          })}
        </span> : null}
        utility={account ? <span style={{ display: 'flex', alignItems: 'center', gap: 16 }}>
          {/*
            FE-002 — 사업장 표시. 가게가 없으면(온보딩 미완) 이 영역 자체를 감추고,
            하나뿐이면 고를 것이 없으므로 드롭다운을 열지 않는다.
            조회에 실패하면 이전에 보던 이름을 대신 보여주지 않는다 — 없는 값을 지어내지 않는다.
          */}
          {businesses.isError ? (
            <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)' }}>
              가게 정보를 불러오지 못했어요
            </span>
          ) : current ? (
            <span style={{ position: 'relative' }}>
              <button type="button" disabled={(shops || []).length < 2}
                onClick={() => setShopOpen(v => !v)}
                aria-haspopup={(shops || []).length > 1 ? 'listbox' : undefined}
                aria-expanded={(shops || []).length > 1 ? shopOpen : undefined}
                style={{
                  all: 'unset', cursor: (shops || []).length > 1 ? 'pointer' : 'default',
                  display: 'flex', alignItems: 'center', gap: 6,
                  font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-body)'
                }}>
                <span style={{ display: 'inline-flex', color: 'var(--text-muted)' }}>
                  {prototypeWindow.lineIcon ? prototypeWindow.lineIcon('store', 14) : null}
                </span>
                <span>{current.name}</span>
                {currentIndustry ? (
                  <span style={{ font: 'var(--fw-regular) 10px/1 var(--font-ui)', color: 'var(--text-muted)' }}>
                    {currentIndustry}
                  </span>
                ) : null}
                {(shops || []).length > 1 ? (
                  <span aria-hidden="true" style={{
                    font: '400 9px/1 var(--font-ui)', color: 'var(--text-muted)',
                    transform: shopOpen ? 'rotate(180deg)' : 'none', transition: 'transform .18s'
                  }}>▼</span>
                ) : null}
              </button>
              {shopOpen ? (
                <span role="listbox" aria-label="사업장 선택" style={{
                  position: 'absolute', top: 'calc(100% + 9px)', left: -12, zIndex: 40, minWidth: 168,
                  display: 'flex', flexDirection: 'column',
                  background: 'var(--white)', border: '1px solid var(--line-strong)',
                  animation: 'lfCollapse .16s cubic-bezier(.2,.8,.2,1) both'
                }}>
                  {(shops || []).map((b, k) => {
                    const on = b.businessId === selectedId;
                    return (
                      <button type="button" key={b.businessId} role="option" aria-selected={on}
                        onClick={() => { select(b.businessId); setShopOpen(false); }} style={{
                          all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: 8,
                          padding: '10px 13px', borderTop: k ? '1px solid var(--line-soft)' : 'none',
                          font: 'var(--fw-' + (on ? 'bold' : 'regular') + ') var(--fs-xs)/1.3 var(--font-ui)',
                          color: on ? 'var(--text-title)' : 'var(--text-muted)'
                        }}>
                        <span aria-hidden="true" style={{ width: 10, font: 'var(--fw-bold) 10px/1 var(--font-ui)', color: 'var(--brand)' }}>{on ? '✓' : ''}</span>
                        {/* 목록에는 업종이 없다 — 이름만 보여준다 (BusinessSummary) */}
                        <span>{b.name}</span>
                      </button>
                    );
                  })}
                </span>
              ) : null}
            </span>
          ) : null}
          {businesses.isError || current ? <span style={{ width: 1, height: 11, background: 'var(--line)' }} /> : null}
          <span style={{ position: 'relative' }}>
            <button type="button" onClick={() => setAlertOpen(v => !v)} style={{
              all: 'unset', cursor: 'pointer', display: 'inline-flex', alignItems: 'center', gap: 5,
              font: 'var(--fw-' + (alertOpen ? 'bold' : 'regular') + ') var(--fs-xs)/1 var(--font-ui)',
              color: alertOpen ? 'var(--text-title)' : 'var(--text-muted)'
            }}>
              알림
              {unread ? (
                <span style={{
                  minWidth: 15, height: 15, padding: '0 4px', boxSizing: 'border-box', borderRadius: 8,
                  display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                  background: 'var(--brand)', color: 'var(--white)', font: 'var(--fw-bold) 9px/1 var(--font-num)'
                }}>{unread}</span>
              ) : null}
            </button>
            {alertOpen ? (
              <prototypeWindow.AlertPanel key={alerts.scopeId} onDetail={id => { alerts.selectAlert(id); onAlerts && onAlerts(id); }} onClose={() => setAlertOpen(false)} />
            ) : null}
          </span>
          <button type="button" onClick={onMypage} style={{
            all: 'unset', cursor: 'pointer',
            font: 'var(--fw-regular) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-muted)'
          }}>마이페이지</button>
        </span> : null}
      />
      {kpis ? (
        <div style={{
          display: 'flex', alignItems: 'center', gap: 28, padding: '18px 48px 0'
        }}>
          {kpis}
        </div>
      ) : null}
      {subnav ? (
        <div className="prototype-subnav" style={{ display: 'flex', gap: 30, padding: '26px 48px 0' }}>
          {subnav.map(([label, key, badge]) => {
            const on = subValue === key;
            return (
              <button type="button" key={key} aria-current={on ? 'page' : undefined} onClick={() => onSub && onSub(key)} style={{
                all: 'unset', cursor: 'pointer', position: 'relative',
                display: 'flex', alignItems: 'center', gap: 6, padding: '0 0 12px',
                font: 'var(--fw-bold) var(--fs-body)/1.3 var(--font-ui)',
                color: on ? 'var(--brand)' : 'var(--text-muted)',
                transition: 'color .22s ease'
              }}>
                {label}
                {badge ? <span style={{
                  minWidth: 17, height: 17, padding: '0 5px', boxSizing: 'border-box', borderRadius: 9,
                  display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
                  background: on ? 'var(--brand)' : 'var(--ivory-100)',
                  color: on ? 'var(--white)' : 'var(--text-muted)', font: 'var(--fw-bold) 10px/1 var(--font-num)'
                }}>{badge}</span> : null}
                <span style={{
                  position: 'absolute', left: 0, right: 0, bottom: 0, height: 2,
                  background: 'var(--brand)', transformOrigin: 'left center',
                  transform: on ? 'scaleX(1)' : 'scaleX(0)', opacity: on ? 1 : 0,
                  transition: 'transform .32s cubic-bezier(.2,.8,.2,1), opacity .24s ease'
                }} />
              </button>
            );
          })}
        </div>
      ) : null}
      {steps ? (
        <div style={{ padding: '32px 48px 0' }}>
          <StepBar onSelect={onStep} steps={D.steps.map((t, i) => ({
            title: t, caption: D.stepCaptions[i],
            state: i === step ? 'active' : i < step ? 'done' : 'todo'
          }))} />
        </div>
      ) : null}
      <main className="prototype-main" style={{
        flex: 1, padding: steps ? '24px 48px 0' : subnav ? '26px 48px 0' : '32px 48px 0', display: 'flex', gap: 'var(--gutter)',
        flexDirection: column ? 'column' : 'row', alignItems: 'stretch', minHeight: 0
      }}>
        {children}
      </main>
      <div style={{ height: 'var(--footer-h)', flex: '0 0 auto' }} />
    </div>
  );
};

prototypeWindow.TimelineStage = function TimelineStage({ locks = {}, footerNote, cards, rows = 3, header, actions, below }) {
  const { Panel, Timeline, TimelineSlot, GameCard, Button, IconButton } = DS;
  const D = prototypeWindow.LF_DATA;
  const list = cards || Object.values(D.cards);
  return (
    <Panel
      icon={<span style={{ fontSize: 15 }}>🗓</span>}
      title="1년 타임라인" subtitle="카드를 드래그하여 원하는 월에 배치하세요" pad={false}
      style={{ flex: 1, minWidth: 0 }}
      actions={<>
        {actions}
        <Button variant="secondary" size="sm" icon="📍">오늘로 이동</Button>
      </>}
    >
      {header ? <div style={{ padding: '0 var(--card-pad) 12px' }}>{header}</div> : null}
      <div style={{ padding: '0 var(--card-pad)' }}>
        <Timeline rows={rows} rowHeight={62} sceneryHeight={104}>
          {list.map(c => (
            <TimelineSlot key={c.id} month={c.month} row={c.row} rowHeight={62}>
              <GameCard category={c.category} label={c.timelineLabel} amount={c.amount}
                icon={prototypeWindow.pxIcon(c.icon)} locked={!!locks[c.id]} />
            </TimelineSlot>
          ))}
        </Timeline>
      </div>
      {below ? <div style={{ padding: '14px var(--card-pad) 0' }}>{below}</div> : null}
      <footer style={{
        display: 'flex', alignItems: 'center', gap: 16, padding: '11px var(--card-pad)',
        borderTop: '1px solid var(--line-soft)', marginTop: 12
      }}>
        <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.5 var(--font-ui)', color: 'var(--text-muted)', flex: 1 }}>{footerNote}</span>
        {[['decision', '의사결정'], ['shock', '갑작스런 변화'], ['sudden', '돌발 지출']].map(([k, l]) => (
          <span key={k} style={{ display: 'inline-flex', alignItems: 'center', gap: 6, font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-body)' }}>
            <span style={{ width: 9, height: 9, borderRadius: 3, background: `var(--${k}-dot)` }} />{l}
          </span>
        ))}
      </footer>
    </Panel>
  );
};

