// @ts-nocheck -- mechanically preserved v7 component behavior; typed at the module boundary.
/* eslint-disable */
import React from 'react'
import { createPortal } from 'react-dom'
const LFASSET = (name: string) => `/assets/images/${name}`
const NS: Record<string, any> = {};
(function(){

const PAD = { sm: '6px 12px', md: '10px 16px', lg: '12px 20px' };
const FS = { sm: '12px', md: '13px', lg: '14px' };

function Button({
  variant = 'primary', size = 'md', icon, trailing, full = false,
  disabled = false, onClick, children, style, ...rest
}) {
  const [hover, setHover] = React.useState(false);
  const [press, setPress] = React.useState(false);

  const base = {
    display: 'inline-flex', alignItems: 'center', justifyContent: 'center', gap: '6px',
    font: `var(--fw-bold) ${FS[size]}/1 var(--font-ui)`,
    padding: PAD[size], borderRadius: 'var(--radius-md)', cursor: disabled ? 'default' : 'pointer',
    width: full ? '100%' : 'auto', boxSizing: 'border-box', whiteSpace: 'nowrap',
    transition: 'background var(--dur) var(--ease), border-color var(--dur) var(--ease), transform var(--dur-fast)',
    opacity: disabled ? 0.45 : 1,
    transform: press && !disabled ? 'translateY(1px)' : 'none'
  };

  const skins = {
    primary: {
      background: hover && !disabled ? 'var(--purple-700)' : 'var(--purple-600)',
      color: 'var(--white)', border: '1px solid transparent',
      boxShadow: press ? 'none' : 'var(--shadow-btn)'
    },
    secondary: {
      background: hover && !disabled ? 'var(--purple-50)' : 'var(--white)',
      color: 'var(--ink-700)',
      border: `1px solid ${hover && !disabled ? 'var(--purple-200)' : 'var(--line)'}`,
      boxShadow: 'var(--shadow-card)'
    },
    ghost: {
      background: hover && !disabled ? 'var(--purple-50)' : 'transparent',
      color: 'var(--ink-500)', border: '1px solid transparent'
    }
  };

  return (
    <button
      type="button" disabled={disabled} onClick={disabled ? undefined : onClick}
      onMouseEnter={() => setHover(true)} onMouseLeave={() => { setHover(false); setPress(false); }}
      onMouseDown={() => setPress(true)} onMouseUp={() => setPress(false)}
      style={{ ...base, ...skins[variant], ...style }} {...rest}
    >
      {icon ? <span style={{ display: 'flex', alignItems: 'center' }}>{icon}</span> : null}
      <span>{children}</span>
      {trailing ? <span style={{ display: 'flex', alignItems: 'center', opacity: 0.9 }}>{trailing}</span> : null}
    </button>
  );
}

NS.Button=Button;
})();
(function(){

const SIZE = { sm: 24, md: 28, lg: 32 };

function IconButton({ size = 'md', label, active = false, onClick, children, style, ...rest }) {
  const [hover, setHover] = React.useState(false);
  const s = SIZE[size];
  return (
    <button
      type="button" aria-label={label} onClick={onClick}
      onMouseEnter={() => setHover(true)} onMouseLeave={() => setHover(false)}
      style={{
        width: s, height: s, display: 'inline-flex', alignItems: 'center', justifyContent: 'center',
        borderRadius: 'var(--radius-sm)', cursor: 'pointer', padding: 0,
        background: active ? 'var(--purple-50)' : hover ? 'var(--purple-50)' : 'var(--white)',
        border: `1px solid ${active ? 'var(--purple-200)' : 'var(--line)'}`,
        color: active ? 'var(--purple-700)' : 'var(--ink-500)',
        font: `var(--fw-bold) 13px/1 var(--font-ui)`,
        transition: 'background var(--dur) var(--ease)', ...style
      }}
      {...rest}
    >
      {children}
    </button>
  );
}

NS.IconButton=IconButton;
})();
(function(){

function Panel({ icon, title, subtitle, count, actions, pad = true, children, style }) {
  return (
    <section style={{
      background: 'var(--surface-card)', border: '1px solid var(--border-card)',
      borderRadius: 'var(--radius-lg)', boxShadow: 'var(--shadow-panel)',
      display: 'flex', flexDirection: 'column', minWidth: 0, ...style
    }}>
      {(title || actions) && (
        <header style={{
          display: 'flex', alignItems: 'flex-start', gap: '8px',
          padding: '20px var(--card-pad)', paddingBottom: subtitle ? '12px' : '14px'
        }}>
          {icon ? <span style={{ display: 'flex', alignItems: 'center', marginTop: '1px' }}>{icon}</span> : null}
          <div style={{ flex: 1, minWidth: 0 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
              <h3 style={{ margin: 0, font: 'var(--fw-bold) var(--fs-h3)/1.35 var(--font-ui)', color: 'var(--text-title)', textWrap: 'pretty', minWidth: 0 }}>{title}</h3>
              {count != null && (
                <span style={{
                  font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)', color: 'var(--purple-700)',
                  background: 'var(--purple-50)', border: '1px solid var(--purple-100)',
                  borderRadius: 'var(--radius-pill)', padding: '3px 7px'
                }}>{count}</span>
              )}
            </div>
            {subtitle ? <p style={{ margin: '3px 0 0', font: 'var(--fw-regular) var(--fs-sm)/1.45 var(--font-ui)', color: 'var(--text-muted)' }}>{subtitle}</p> : null}
          </div>
          {actions ? <div style={{ display: 'flex', gap: '6px', alignItems: 'center' }}>{actions}</div> : null}
        </header>
      )}
      <div style={{ padding: pad ? '0 var(--card-pad) var(--card-pad)' : 0, flex: 1, minHeight: 0 }}>{children}</div>
    </section>
  );
}

NS.Panel=Panel;
})();
(function(){
const CAT = {
  decision: { bg: 'var(--decision-bg)', line: 'var(--decision-line)', text: 'var(--decision-text)', dot: 'var(--decision-dot)' },
  shock: { bg: 'var(--shock-bg)', line: 'var(--shock-line)', text: 'var(--shock-text)', dot: 'var(--shock-dot)' },
  cost: { bg: 'var(--cost-bg)', line: 'var(--cost-line)', text: 'var(--cost-text)', dot: 'var(--cost-dot)' },
  sudden: { bg: 'var(--sudden-bg)', line: 'var(--sudden-line)', text: 'var(--sudden-text)', dot: 'var(--sudden-dot)' },
  neutral: { bg: 'var(--white)', line: 'var(--line)', text: 'var(--ink-700)', dot: 'var(--ink-300)' }
};

function GameCard({
  category = 'decision', icon, label, amount, sub, locked = false, selected = false,
  variant = 'card', dragging = false, onClick, style, ...rest
}) {
  const c = CAT[category] || CAT.neutral;
  const [hover, setHover] = React.useState(false);
  const chip = variant === 'chip';
  return (
    <div
      role={onClick ? 'button' : undefined} onClick={onClick}
      onMouseEnter={() => setHover(true)} onMouseLeave={() => setHover(false)}
      style={{
        display: 'flex', flexDirection: chip ? 'row' : 'column', alignItems: chip ? 'center' : 'flex-start',
        gap: chip ? '7px' : '3px', boxSizing: 'border-box',
        padding: chip ? 'var(--chip-pad-y) var(--chip-pad-x)' : '9px 12px',
        background: c.bg, borderRadius: 'var(--radius-md)',
        border: `${selected ? 2 : 1}px solid ${selected ? c.dot : c.line}`,
        boxShadow: dragging ? 'var(--shadow-lift)' : 'var(--shadow-card)',
        transform: dragging ? 'rotate(-1.5deg)' : hover && onClick ? 'translateY(-1px)' : 'none',
        opacity: locked ? 0.92 : 1, cursor: onClick ? 'pointer' : 'default',
        transition: 'transform var(--dur) var(--ease), box-shadow var(--dur) var(--ease)',
        minWidth: chip ? 0 : '104px', ...style
      }}
      {...rest}
    >
      <div style={{ display: 'flex', alignItems: 'center', gap: '6px', width: '100%' }}>
        {icon ? <span style={{ display: 'flex', width: 16, height: 16, imageRendering: 'pixelated', flex: '0 0 auto' }}>{icon}</span> : null}
        <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: c.text, flex: 1, minWidth: 0 }}>{label}</span>
        {locked ? <span title="고정됨" style={{ fontSize: '11px', lineHeight: 1, opacity: 0.75 }}>🔒</span> : null}
        {chip && amount ? <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)', color: c.text, opacity: 0.85 }}>{amount}</span> : null}
      </div>
      {!chip && amount ? (
        <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1.3 var(--font-num)', color: c.text, opacity: 0.85, paddingLeft: icon ? '22px' : 0 }}>{amount}</span>
      ) : null}
      {!chip && sub ? (
        <span style={{ font: 'var(--fw-regular) 10px/1.3 var(--font-num)', color: c.text, opacity: 0.6, paddingLeft: icon ? '22px' : 0 }}>{sub}</span>
      ) : null}
    </div>
  );
}

NS.GameCard=GameCard;
})();
(function(){

function StatCard({ icon, label, value, tone = 'neutral', badge, caption, style }) {
  const color = tone === 'up' ? 'var(--money-in)' : tone === 'down' ? 'var(--money-out)' : 'var(--text-title)';
  return (
    <div style={{
      background: 'var(--surface-card)', border: '1px solid var(--border-card)',
      borderRadius: 'var(--radius-lg)', boxShadow: 'var(--shadow-card)',
      padding: '14px 16px', display: 'flex', flexDirection: 'column', gap: '6px', minWidth: 0, ...style
    }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: '7px' }}>
        {icon ? <span style={{ display: 'flex', imageRendering: 'pixelated' }}>{icon}</span> : null}
        <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.35 var(--font-ui)', color: 'var(--text-body)', minWidth: 0 }}>{label}</span>
      </div>
      <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}>
        <span style={{ font: 'var(--fw-bold) var(--fs-kpi)/1.15 var(--font-num)', color, fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap', minWidth: 0 }}>{value}</span>
        {badge}
      </div>
      {caption ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{caption}</span> : null}
    </div>
  );
}

NS.StatCard=StatCard;
})();
(function(){

function OptionCard({ icon, title, subtitle, selected = false, expanded = false, onToggle, children, style }) {
  const [hover, setHover] = React.useState(false);
  return (
    <div
      onMouseEnter={() => setHover(true)} onMouseLeave={() => setHover(false)}
      style={{
        background: selected ? 'var(--blue-50)' : hover ? 'var(--purple-50)' : 'var(--white)',
        border: `${selected ? 2 : 1}px solid ${selected ? 'var(--blue-500)' : 'var(--line)'}`,
        borderRadius: 'var(--radius-md)', boxShadow: 'var(--shadow-card)', overflow: 'hidden',
        transition: 'background var(--dur) var(--ease), border-color var(--dur) var(--ease)', ...style
      }}
    >
      <button type="button" onClick={onToggle} style={{
        all: 'unset', boxSizing: 'border-box', width: '100%', display: 'flex', alignItems: 'center',
        gap: '9px', padding: '11px 12px', cursor: 'pointer'
      }}>
        {icon ? <span style={{ display: 'flex' }}>{icon}</span> : null}
        <span style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: '2px' }}>
          <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: selected ? 'var(--blue-600)' : 'var(--text-title)' }}>{title}</span>
          {subtitle ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{subtitle}</span> : null}
        </span>
        {selected ? (
          <span style={{
            width: 18, height: 18, borderRadius: 'var(--radius-pill)', background: 'var(--blue-500)',
            color: 'var(--white)', font: 'var(--fw-bold) 11px/18px var(--font-ui)', textAlign: 'center'
          }}>✓</span>
        ) : null}
        <span style={{ color: 'var(--ink-300)', font: 'var(--fw-bold) 12px/1 var(--font-ui)' }}>{expanded ? '⌃' : '⌄'}</span>
      </button>
      {expanded && children ? (
        <div style={{
          borderTop: '1px solid var(--line-soft)', padding: '11px 12px',
          font: 'var(--fw-regular) var(--fs-sm)/1.65 var(--font-ui)', color: 'var(--text-body)'
        }}>{children}</div>
      ) : null}
    </div>
  );
}

NS.OptionCard=OptionCard;
})();
(function(){

// 눈 아이콘 두 상태(보기/가리기). type="password" Input 전용이라 여기 안에만 둔다.
const EyeIcon = ({ crossed }) => (
  <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M1.5 12S5 5 12 5s10.5 7 10.5 7-3.5 7-10.5 7S1.5 12 1.5 12Z" />
    <circle cx="12" cy="12" r="3" />
    {crossed ? <line x1="2.5" y1="21.5" x2="21.5" y2="2.5" /> : null}
  </svg>
);

function Input({ label, hint, icon, trailing, size = 'md', style, wrapStyle, id: givenId, onFocus, onBlur, type, ...rest }) {
  const [focus, setFocus] = React.useState(false);
  // 비밀번호 필드에서만 쓴다 — 오타를 눈으로 확인할 수 있게 (FE-018).
  const [reveal, setReveal] = React.useState(false);
  const isPassword = type === 'password';
  // 라벨과 입력을 연결한다 — 스크린리더·라벨 클릭·테스트 조회가 모두 이것에 의존한다 (FE-018).
  const generatedId = React.useId();
  const id = givenId || generatedId;
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '6px', ...wrapStyle }}>
      {label ? (
        <label htmlFor={id} style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-body)' }}>{label}</label>
      ) : null}
      <div style={{
        display: 'flex', alignItems: 'center', gap: '7px',
        background: 'transparent', borderRadius: 0,
        borderBottom: `1px solid ${focus ? 'var(--ink-900)' : 'var(--line-strong)'}`,
        padding: size === 'sm' ? '5px 2px' : '9px 2px',
        transition: 'border-color var(--dur) var(--ease)'
      }}>
        {icon ? <span style={{ display: 'flex', color: 'var(--ink-300)' }}>{icon}</span> : null}
        <input
          id={id}
          type={isPassword ? (reveal ? 'text' : 'password') : type}
          onFocus={e => { setFocus(true); onFocus && onFocus(e); }}
          onBlur={e => { setFocus(false); onBlur && onBlur(e); }}
          style={{
            all: 'unset', flex: 1, minWidth: 0,
            font: `var(--fw-regular) ${size === 'sm' ? 'var(--fs-sm)' : 'var(--fs-body)'}/1.4 var(--font-ui)`,
            color: 'var(--text-title)', ...style
          }}
          {...rest}
        />
        {isPassword ? (
          <button type="button" onClick={() => setReveal(v => !v)}
            aria-label={reveal ? '비밀번호 숨기기' : '비밀번호 표시'}
            style={{ all: 'unset', cursor: 'pointer', display: 'flex', color: 'var(--ink-300)' }}>
            <EyeIcon crossed={reveal} />
          </button>
        ) : trailing}
      </div>
      {hint ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.4 var(--font-ui)', color: 'var(--text-muted)' }}>{hint}</span> : null}
    </div>
  );
}

NS.Input=Input;
})();
(function(){

function Select({ options = [], size = 'md', style, ...rest }) {
  return (
    <div style={{ position: 'relative', display: 'inline-flex', ...style }}>
      <select
        style={{
          appearance: 'none', WebkitAppearance: 'none',
          background: 'var(--white)', border: '1px solid var(--line)', borderRadius: 'var(--radius-sm)',
          padding: size === 'sm' ? '5px 26px 5px 9px' : '8px 30px 8px 11px',
          font: `var(--fw-medium) ${size === 'sm' ? 'var(--fs-sm)' : 'var(--fs-body)'}/1.3 var(--font-ui)`,
          color: 'var(--text-body)', cursor: 'pointer', width: '100%'
        }}
        {...rest}
      >
        {options.map(o => {
          const value = typeof o === 'string' ? o : o.value;
          const label = typeof o === 'string' ? o : o.label;
          return <option key={value} value={value}>{label}</option>;
        })}
      </select>
      <span style={{
        position: 'absolute', right: size === 'sm' ? 9 : 11, top: '50%', transform: 'translateY(-50%)',
        pointerEvents: 'none', color: 'var(--ink-300)', font: 'var(--fw-bold) 10px/1 var(--font-ui)'
      }}>⌄</span>
    </div>
  );
}

NS.Select=Select;
})();
(function(){

function LockRow({ icon, label, amount, checked = false, locked = false, onToggle, style }) {
  const [hover, setHover] = React.useState(false);
  return (
    <div
      onMouseEnter={() => setHover(true)} onMouseLeave={() => setHover(false)}
      style={{
        display: 'flex', alignItems: 'center', gap: '9px',
        padding: '9px 10px', borderRadius: 'var(--radius-md)',
        background: checked ? 'var(--blue-50)' : hover ? 'var(--purple-50)' : 'var(--white)',
        border: `1px solid ${checked ? 'var(--blue-200)' : 'var(--line)'}`,
        transition: 'background var(--dur) var(--ease)', ...style
      }}
    >
      {icon ? <span style={{ display: 'flex', imageRendering: 'pixelated' }}>{icon}</span> : null}
      <span style={{ flex: 1, minWidth: 0, font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: 'var(--text-title)' }}>{label}</span>
      {amount ? <span style={{ font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)', color: 'var(--text-muted)' }}>{amount}</span> : null}
      <button type="button" onClick={onToggle} aria-pressed={checked} aria-label="핵심 카드로 고정" style={{
        all: 'unset', cursor: 'pointer', display: 'flex', alignItems: 'center', gap: '3px',
        background: checked ? 'var(--blue-500)' : 'var(--ivory-100)',
        border: `1px solid ${checked ? 'var(--blue-500)' : 'var(--line)'}`,
        borderRadius: 'var(--radius-sm)', padding: '3px 6px',
        color: checked ? 'var(--white)' : 'var(--ink-300)',
        font: 'var(--fw-bold) 10px/1 var(--font-ui)'
      }}>
        {checked ? '✓' : ''}<span style={{ fontSize: '11px' }}>{locked || checked ? '🔒' : '🔓'}</span>
      </button>
    </div>
  );
}

NS.LockRow=LockRow;
})();
(function(){

const MONTHS = ['1월','2월','3월','4월','5월','6월','7월','8월','9월','10월','11월','12월'];

function Timeline({
  months = MONTHS, children, rowHeight = 46, rows = 5, scenery = false, sceneryHeight = 96,
  sceneryStrip = LFASSET('scenery-strip.png'), style
}) {
  return (
    <div style={{
      border: '1px solid var(--line)', borderRadius: 'var(--radius-md)',
      background: 'var(--white)', overflow: 'hidden', ...style
    }}>
      <div style={{ display: 'grid', gridTemplateColumns: `repeat(${months.length}, 1fr)`, background: 'var(--ivory-100)', borderBottom: '1px solid var(--line)' }}>
        {months.map((m, i) => (
          <div key={m} style={{
            padding: '7px 0', textAlign: 'center',
            font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-ui)', color: 'var(--text-body)',
            borderLeft: i ? '1px dashed var(--line-dash)' : 'none'
          }}>{m}</div>
        ))}
      </div>
      <div style={{ position: 'relative', height: rows * rowHeight + sceneryHeight }}>
        <div style={{ position: 'absolute', inset: 0, display: 'grid', gridTemplateColumns: `repeat(${months.length}, 1fr)` }}>
          {months.map((m, i) => (
            <span key={m} style={{ borderLeft: i ? '1px dashed var(--line-soft)' : 'none' }} />
          ))}
        </div>
        {scenery && (
          <img src={sceneryStrip} alt="" style={{
            position: 'absolute', bottom: 0, left: 0, width: '100%', height: sceneryHeight,
            objectFit: 'cover', objectPosition: 'bottom', imageRendering: 'pixelated', pointerEvents: 'none'
          }} />
        )}
        <div style={{ position: 'relative', height: '100%' }}>{children}</div>
      </div>
    </div>
  );
}

/** Positions any node (normally a GameCard) at a month / row slot on the Timeline. */
function TimelineSlot({ month = 1, row = 0, rowHeight = 46, months = 12, children, style }) {
  return (
    <div style={{
      position: 'absolute', left: `calc(${((month - 1) / months) * 100}% + 6px)`,
      top: row * rowHeight + 8, minWidth: 112, ...style
    }}>{children}</div>
  );
}

NS.Timeline=Timeline;NS.TimelineSlot=TimelineSlot;
})();
(function(){

function DataTable({ columns = [], rows = [], style }) {
  return (
    <div style={{ overflowX: 'auto', ...style }}>
      <table style={{ width: '100%', borderCollapse: 'collapse', font: 'var(--fw-regular) var(--fs-sm)/1.4 var(--font-ui)' }}>
        <thead>
          <tr>
            {columns.map(c => (
              <th key={c.key} style={{
                textAlign: c.align || 'left', padding: '8px 10px',
                background: 'var(--ivory-100)', color: 'var(--text-muted)',
                font: 'var(--fw-bold) var(--fs-xs)/1.2 var(--font-ui)',
                borderBottom: '1px solid var(--line)', whiteSpace: 'nowrap', width: c.width
              }}>{c.label}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => (
            <tr key={i}>
              {columns.map(c => (
                <td key={c.key} style={{
                  textAlign: c.align || 'left', padding: '9px 10px',
                  borderBottom: '1px solid var(--line-soft)', color: 'var(--text-body)',
                  fontVariantNumeric: c.align === 'right' ? 'tabular-nums' : 'normal',
                  fontWeight: c.strong ? 'var(--fw-bold)' : 'var(--fw-regular)'
                }}>{r[c.key]}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

NS.DataTable=DataTable;
})();
(function(){

function LineChart({
  labels = [], series = [], height = 220, unit = '', showZero = true, valueLabels = true, style
}) {
  const all = series.flatMap(s => s.values);
  const max = Math.max(...all, 0), min = Math.min(...all, 0);
  const pad = (max - min) * 0.18 || 1;
  const hi = max + pad, lo = min - pad;
  const W = 1000, H = 320, L = 66, R = 16, T = 18, B = 34;
  const px = i => L + (i * (W - L - R)) / Math.max(labels.length - 1, 1);
  const py = v => T + ((hi - v) / (hi - lo)) * (H - T - B);
  const ticks = 5;

  return (
    <div style={{ width: '100%', ...style }}>
      <svg viewBox={`0 0 ${W} ${H}`} style={{ width: '100%', height, display: 'block' }}>
        {Array.from({ length: ticks }).map((_, i) => {
          const v = lo + ((hi - lo) * i) / (ticks - 1);
          return (
            <g key={i}>
              <line x1={L} x2={W - R} y1={py(v)} y2={py(v)} stroke="var(--line-soft)" strokeWidth="1" />
              <text x={L - 8} y={py(v) + 4} textAnchor="end" fill="var(--ink-400)" style={{ font: '400 11px var(--font-num)' }}>
                {Math.round(v).toLocaleString()}{unit}
              </text>
            </g>
          );
        })}
        {showZero && lo < 0 && hi > 0 && (
          <line x1={L} x2={W - R} y1={py(0)} y2={py(0)} stroke="var(--ink-300)" strokeWidth="1" strokeDasharray="5 4" />
        )}
        {labels.map((l, i) => (
          <text key={l} x={px(i)} y={H - 12} textAnchor="middle" fill="var(--ink-500)" style={{ font: '700 11px var(--font-ui)' }}>{l}</text>
        ))}
        {series.map((s, si) => (
          <g key={s.name}>
            <polyline
              fill="none" stroke={s.color} strokeWidth="2.5" strokeLinejoin="round" strokeLinecap="round"
              strokeDasharray={s.dashed ? '6 5' : undefined}
              points={s.values.map((v, i) => `${px(i)},${py(v)}`).join(' ')}
            />
            {s.values.map((v, i) => (
              <g key={i}>
                <circle cx={px(i)} cy={py(v)} r="3.5" fill="var(--white)" stroke={s.color} strokeWidth="2" />
                {valueLabels && (
                  <text x={px(i)} y={py(v) - (si ? 12 : -18)} textAnchor="middle" fill={s.color} style={{ font: '700 10px var(--font-num)' }}>
                    {v.toLocaleString()}
                  </text>
                )}
              </g>
            ))}
          </g>
        ))}
      </svg>
      <div style={{ display: 'flex', gap: '16px', justifyContent: 'center', paddingTop: '6px' }}>
        {series.map(s => (
          <span key={s.name} style={{ display: 'inline-flex', alignItems: 'center', gap: '6px', font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-ui)', color: 'var(--text-body)' }}>
            <span style={{ width: 14, height: 3, borderRadius: 2, background: s.color }} />{s.name}
          </span>
        ))}
      </div>
    </div>
  );
}

NS.LineChart=LineChart;
})();
(function(){

const TONES = {
  success: ['var(--success-bg)', 'var(--success-line)', 'var(--success-text)'],
  warn: ['var(--warn-bg)', 'var(--warn-line)', 'var(--warn-text)'],
  danger: ['var(--danger-bg)', 'var(--danger-line)', 'var(--danger-text)'],
  info: ['var(--info-bg)', 'var(--info-line)', 'var(--info-text)'],
  accent: ['var(--purple-50)', 'var(--purple-200)', 'var(--purple-700)'],
  decision: ['var(--decision-bg)', 'var(--decision-line)', 'var(--decision-text)'],
  shock: ['var(--shock-bg)', 'var(--shock-line)', 'var(--shock-text)'],
  cost: ['var(--cost-bg)', 'var(--cost-line)', 'var(--cost-text)'],
  sudden: ['var(--sudden-bg)', 'var(--sudden-line)', 'var(--sudden-text)'],
  neutral: ['var(--ivory-100)', 'var(--line)', 'var(--ink-500)']
};

function Badge({ tone = 'neutral', icon, size = 'md', children, style }) {
  const [bg, line, text] = TONES[tone] || TONES.neutral;
  return (
    <span style={{
      display: 'inline-flex', alignItems: 'center', gap: '4px',
      background: bg, border: `1px solid ${line}`, color: text,
      borderRadius: 'var(--radius-pill)',
      padding: size === 'sm' ? '2px 7px' : '3px 9px',
      font: `var(--fw-bold) ${size === 'sm' ? '10px' : 'var(--fs-xs)'}/1.3 var(--font-ui)`,
      whiteSpace: 'nowrap', ...style
    }}>
      {icon}{children}
    </span>
  );
}

NS.Badge=Badge;
})();
(function(){

const TONES = {
  warn: ['var(--warn-bg)', 'var(--warn-line)', 'var(--warn-text)', '💡'],
  info: ['var(--info-bg)', 'var(--info-line)', 'var(--info-text)', 'ⓘ']
};

function TipBox({ tone = 'warn', label, icon, children, style }) {
  const [bg, line, text, fallback] = TONES[tone] || TONES.warn;
  return (
    <div style={{
      display: 'flex', gap: '8px', alignItems: 'flex-start',
      background: bg, border: `1px solid ${line}`, borderRadius: 'var(--radius-md)',
      padding: '10px 12px', ...style
    }}>
      <span style={{ fontSize: '12px', lineHeight: 1.4 }}>{icon || fallback}</span>
      <div style={{ font: 'var(--fw-regular) var(--fs-xs)/1.55 var(--font-ui)', color: 'var(--text-body)' }}>
        {label ? <b style={{ color: text, marginRight: '6px', font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)' }}>{label}</b> : null}
        {children}
      </div>
    </div>
  );
}

NS.TipBox=TipBox;
})();
(function(){

function ProgressSteps({ steps = [], progress = 0, style }) {
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '18px', ...style }}>
      <div style={{ position: 'relative', display: 'grid', gridTemplateColumns: `repeat(${steps.length}, 1fr)` }}>
        {steps.map((s, i) => {
          const done = s.state === 'done', active = s.state === 'active';
          return (
            <div key={i} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '8px', position: 'relative' }}>
              {i < steps.length - 1 && (
                <span style={{
                  position: 'absolute', top: '13px', left: '50%', width: '100%', height: '3px',
                  background: done ? 'var(--success-text)' : active ? 'var(--blue-200)' : 'var(--line)',
                  borderTop: done || active ? 'none' : '1px dashed var(--line-dash)'
                }} />
              )}
              <span style={{
                width: 27, height: 27, borderRadius: 'var(--radius-pill)', zIndex: 1,
                display: 'flex', alignItems: 'center', justifyContent: 'center',
                background: done ? 'var(--success-text)' : active ? 'var(--blue-500)' : 'var(--white)',
                border: `2px solid ${done ? 'var(--success-text)' : active ? 'var(--blue-500)' : 'var(--line)'}`,
                color: done || active ? 'var(--white)' : 'var(--ink-300)',
                font: 'var(--fw-bold) var(--fs-sm)/1 var(--font-num)'
              }}>{done ? '✓' : i + 1}</span>
              <span style={{ font: 'var(--fw-bold) var(--fs-sm)/1.3 var(--font-ui)', color: active ? 'var(--text-title)' : 'var(--text-body)', textAlign: 'center', whiteSpace: 'nowrap' }}>{s.title}</span>
              {s.caption ? <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.45 var(--font-ui)', color: 'var(--text-muted)', textAlign: 'center' }}>{s.caption}</span> : null}
            </div>
          );
        })}
      </div>
      <div style={{ height: 8, borderRadius: 'var(--radius-pill)', background: 'var(--line-soft)', overflow: 'hidden' }}>
        <div style={{
          width: `${progress}%`, height: '100%', borderRadius: 'var(--radius-pill)',
          background: 'var(--purple-600)', transition: 'width 400ms linear'
        }} />
      </div>
    </div>
  );
}

NS.ProgressSteps=ProgressSteps;
})();
(function(){

function SpeechBubble({ tail = 'left', children, style }) {
  return (
    <div style={{
      position: 'relative', background: 'var(--white)', border: '1px solid var(--line)',
      borderRadius: 'var(--radius-md)', boxShadow: 'var(--shadow-card)',
      padding: '8px 11px', font: 'var(--fw-bold) var(--fs-xs)/1.55 var(--font-ui)',
      color: 'var(--text-body)', maxWidth: '210px', ...style
    }}>
      {children}
      <span style={{
        position: 'absolute', top: '18px', [tail]: '-5px', width: 9, height: 9,
        background: 'var(--white)', borderLeft: '1px solid var(--line)', borderBottom: '1px solid var(--line)',
        transform: tail === 'left' ? 'rotate(45deg)' : 'rotate(-135deg)'
      }} />
    </div>
  );
}

NS.SpeechBubble=SpeechBubble;
})();
(function(){

const TONES = {
  danger: ['var(--danger-bg)', 'var(--danger-text)'],
  warn: ['var(--warn-bg)', 'var(--warn-text)'],
  success: ['var(--success-bg)', 'var(--success-text)'],
  info: ['var(--info-bg)', 'var(--info-text)']
};

function InsightItem({ tone = 'info', icon, children, style }) {
  const [bg, text] = TONES[tone] || TONES.info;
  return (
    <div style={{
      display: 'flex', gap: '9px', alignItems: 'flex-start',
      padding: '9px 10px', borderRadius: 'var(--radius-md)',
      background: 'var(--white)', border: '1px solid var(--line-soft)', ...style
    }}>
      <span style={{
        flex: '0 0 auto', width: 20, height: 20, borderRadius: 'var(--radius-pill)',
        background: bg, color: text, display: 'flex', alignItems: 'center', justifyContent: 'center',
        font: 'var(--fw-bold) 11px/1 var(--font-ui)'
      }}>{icon || '•'}</span>
      <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.6 var(--font-ui)', color: 'var(--text-body)' }}>{children}</span>
    </div>
  );
}

NS.InsightItem=InsightItem;
})();
(function(){

function StepBar({ steps = [], onSelect, style }) {
  return (
    <nav style={{ display: 'flex', alignItems: 'stretch', gap: '0', ...style }}>
      {steps.map((s, i) => {
        const active = s.state === 'active', done = s.state === 'done';
        return (
          <React.Fragment key={i}>
            <button type="button" onClick={onSelect ? () => onSelect(i) : undefined} style={{
              all: 'unset', boxSizing: 'border-box', flex: 1, minWidth: 0, cursor: onSelect ? 'pointer' : 'default',
              display: 'flex', alignItems: 'center', gap: '9px', padding: '8px 14px',
              background: active ? 'var(--blue-50)' : 'var(--white)',
              border: `${active ? 2 : 1}px solid ${active ? 'var(--blue-500)' : 'var(--line)'}`,
              borderRadius: 'var(--radius-md)', boxShadow: 'var(--shadow-card)',
              transition: 'background var(--dur) var(--ease)'
            }}>
              <span style={{
                flex: '0 0 auto', width: 22, height: 22, borderRadius: 'var(--radius-pill)',
                display: 'flex', alignItems: 'center', justifyContent: 'center',
                background: active ? 'var(--blue-500)' : done ? 'var(--success-bg)' : 'var(--ivory-100)',
                border: done ? '1px solid var(--success-line)' : '1px solid transparent',
                color: active ? 'var(--white)' : done ? 'var(--success-text)' : 'var(--ink-300)',
                font: 'var(--fw-bold) var(--fs-xs)/1 var(--font-num)'
              }}>{done ? '✓' : i + 1}</span>
              <span style={{ display: 'flex', flexDirection: 'column', gap: '1px', minWidth: 0 }}>
                <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.2 var(--font-ui)', color: active ? 'var(--blue-600)' : 'var(--text-title)' }}>{s.title}</span>
                <span style={{ font: 'var(--fw-regular) var(--fs-xs)/1.35 var(--font-ui)', color: 'var(--text-muted)', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{s.caption}</span>
              </span>
              {done && <span style={{ marginLeft: 'auto', color: 'var(--success-text)', font: 'var(--fw-bold) 12px/1 var(--font-ui)' }}>✓</span>}
            </button>
            {i < steps.length - 1 && (
              <span style={{ flex: '0 0 26px', alignSelf: 'center', borderTop: '2px dashed var(--line-dash)', height: 0 }} />
            )}
          </React.Fragment>
        );
      })}
    </nav>
  );
}

NS.StepBar=StepBar;
})();
(function(){

function Tabs({ tabs = [], value, onChange, style }) {
  return (
    <div style={{ display: 'inline-flex', gap: '6px', ...style }}>
      {tabs.map(t => {
        const key = typeof t === 'string' ? t : t.value;
        const label = typeof t === 'string' ? t : t.label;
        const active = key === value;
        return (
          <button type="button" key={key} onClick={() => onChange && onChange(key)} style={{
            all: 'unset', cursor: 'pointer', padding: '7px 16px', borderRadius: 'var(--radius-md)',
            background: active ? 'var(--blue-50)' : 'var(--white)',
            border: `${active ? 2 : 1}px solid ${active ? 'var(--blue-500)' : 'var(--line)'}`,
            color: active ? 'var(--blue-600)' : 'var(--text-body)',
            font: `var(--fw-bold) var(--fs-body)/1.2 var(--font-ui)`, whiteSpace: 'nowrap',
            transition: 'background var(--dur) var(--ease)'
          }}>{label}</button>
        );
      })}
    </div>
  );
}

NS.Tabs=Tabs;
})();
(function(){

function Topbar({ logo, tagline, mascot, bubble, kpis, center, art, utility, style }) {
  return (
    <header className="prototype-topbar" style={{ display: 'flex', flexDirection: 'column', background: 'var(--white)', ...style }}>
      {/* 윗층 — 계정·가게 (없으면 자리도 없앰) */}
      {utility ? (
        <div className="prototype-account-row" style={{
          display: 'flex', alignItems: 'center', gap: 18, height: 58, padding: '18px 48px 0',
          boxSizing: 'border-box'
        }}>
          <span style={{ flex: 1 }} />
          {utility}
        </div>
      ) : null}
      {/* 아랫층 — 로고·메뉴 */}
      <div className="prototype-nav-row" style={{
        display: 'flex', alignItems: 'center', gap: 40,
        height: utility ? 72 : 84, padding: utility ? '0 48px' : '14px 48px 0',
        boxSizing: 'border-box', borderBottom: '1px solid var(--line)'
      }}>
        {/*
          메뉴를 화면 정중앙에 둔다. 왼쪽(로고)과 오른쪽 칸을 같은 몫(flex 1 1 0)으로 나눠야 가운데가 맞는다 —
          예전에는 오른쪽에 계정 영역 사본을 숨겨 두어 그 폭만큼 메뉴가 왼쪽으로 쏠렸다.
        */}
        <span className="prototype-nav-side" style={{ flex: '1 1 0', minWidth: 0, display: 'flex', alignItems: 'center', gap: 40 }}>
          {logo}
          {tagline}
        </span>
        {center ? <span style={{ flex: '0 0 auto', minWidth: 0 }}>{center}</span> : null}
        <span className="prototype-nav-side" style={{ flex: '1 1 0', minWidth: 0, display: 'flex', alignItems: 'center', justifyContent: 'flex-end' }}>
          {art}
        </span>
      </div>
    </header>
  );
}

function KpiChip({ icon, value, caption, tone = 'neutral' }) {
  const color = tone === 'up' ? 'var(--money-in)' : tone === 'down' ? 'var(--money-out)' : 'var(--text-title)';
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '2px', alignItems: 'flex-start', flex: '0 0 auto' }}>
      <span style={{ display: 'flex', alignItems: 'center', gap: '5px', whiteSpace: 'nowrap' }}>
        {icon}
        <span style={{ font: 'var(--fw-bold) var(--fs-h4)/1.1 var(--font-num)', color, fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap' }}>{value}</span>
      </span>
      <span style={{ font: 'var(--fw-regular) 10px/1.3 var(--font-ui)', color: 'var(--text-muted)', whiteSpace: 'nowrap' }}>{caption}</span>
    </div>
  );
}

NS.Topbar=Topbar;NS.KpiChip=KpiChip;
})();
(function(){

function Modal({ open = true, icon, title, onClose, toolbar, footer, width = 680, children }) {
  if (!open) return null;
  /*
    body 로 내보낸다. 조상에 transform 이 걸려 있으면 (화면 전환 애니메이션이 fill-mode both 로
    남긴다) fixed 의 기준이 그 조상이 되어, 모달이 화면 일부 안에 갇히고 뒤도 거기까지만
    어두워진다. 어느 화면에서 부르든 같게 덮으려면 문서 최상위에 붙이는 수밖에 없다.
  */
  return createPortal(
    <div style={{
      position: 'fixed', inset: 0, background: 'var(--scrim)', zIndex: 100,
      display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '24px'
    }} onClick={onClose}>
      <div
        onClick={e => e.stopPropagation()}
        style={{
          width, maxWidth: '100%', maxHeight: '100%', overflow: 'auto',
          background: 'var(--white)', border: '1px solid var(--line)',
          borderRadius: 'var(--radius-xl)', boxShadow: 'var(--shadow-modal)',
          animation: 'lf-rise var(--dur) var(--ease)'
        }}
      >
        <header style={{ display: 'flex', alignItems: 'center', gap: '9px', padding: '16px 18px 12px' }}>
          {icon}
          <h2 style={{ margin: 0, flex: 1, font: 'var(--fw-bold) var(--fs-h2)/1.2 var(--font-ui)', color: 'var(--text-title)' }}>{title}</h2>
          <button type="button" onClick={onClose} aria-label="닫기" style={{
            all: 'unset', cursor: 'pointer', color: 'var(--ink-400)',
            font: 'var(--fw-bold) 16px/1 var(--font-ui)', padding: '2px 4px'
          }}>✕</button>
        </header>
        {toolbar ? <div style={{ padding: '0 18px 12px' }}>{toolbar}</div> : null}
        <div style={{ padding: '0 18px 16px' }}>{children}</div>
        {footer ? (
          <footer style={{ padding: '12px 18px 16px', borderTop: '1px solid var(--line-soft)', display: 'flex', justifyContent: 'center', gap: '8px' }}>{footer}</footer>
        ) : null}
      </div>
    </div>,
    document.body
  );
}

NS.Modal=Modal;
})();

export const PrototypeDS = NS;
