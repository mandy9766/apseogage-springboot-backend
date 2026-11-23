// @ts-nocheck -- mechanically preserved v7 screen behavior; typed at the app boundary.
/* eslint-disable */
import React from 'react'
import { A, DS, prototypeWindow } from '@/shared/lib/prototype-runtime'
const LFASSET = A;
(function () {
  /* 모든 화면의 공통 프레임.
     header / footer 가 없어도 같은 높이의 자리를 비워 두어, 본문 시작선이 항상 같습니다. */
  prototypeWindow.Page = function Page({ header, footer, children, align = 'stretch', justify = 'flex-start', gap = 20, pad = true, bodyStyle }) {
    return (
      <div style={{ width: '100%', minWidth: 1280, minHeight: 'var(--app-h, 100vh)', position: 'relative', background: 'var(--bg-app)', boxSizing: 'border-box', display: 'flex', flexDirection: 'column' }}>
        <div style={{
          height: 'var(--topbar-h)', flex: '0 0 auto', boxSizing: 'border-box',
          padding: pad ? '14px 48px 0' : 0, display: 'flex', alignItems: 'center', gap: 20,
          borderBottom: header ? '1px solid var(--line)' : '1px solid transparent'
        }}>
          {header || null}
        </div>
        <div style={{
          flex: 1, minHeight: 0, boxSizing: 'border-box',
          padding: (justify === 'center' ? '0 ' : '40px ') + (pad ? '48px' : '0px'),
          display: 'flex', flexDirection: 'column', gap,
          alignItems: align, justifyContent: justify, ...bodyStyle
        }}>
          {children}
        </div>
        {footer ? (
          <div style={{ height: 'var(--footer-h)', flex: '0 0 auto', boxSizing: 'border-box', display: 'flex', alignItems: 'center', padding: pad ? '0 48px' : 0 }}>
            {footer}
          </div>
        ) : null}
      </div>
    );
  };
})();

(function () {
  const { Panel, Button, Badge, TipBox, InsightItem } = prototypeWindow.DS;

  /* 온보딩 3화면 공통 헤더: 로고 + 단계 표시 */
  prototypeWindow.OnboardHeader = function OnboardHeader({ hideLogo }) {
    return (
      <>
        <span style={{ visibility: hideLogo ? 'hidden' : 'visible' }}><prototypeWindow.Wordmark size={26} /></span>
        <span style={{ flex: 1 }} />
      </>
    );
  };

  /* 헤더 바로 아래에 놓이는 단계 바 */
  prototypeWindow.OnboardStepBand = function OnboardStepBand({ step }) {
    return (
      <div style={{
        alignSelf: 'stretch', display: 'flex', justifyContent: 'center',
        padding: '20px 0 4px'
      }}>
        <prototypeWindow.OnboardSteps step={step} />
      </div>
    );
  };

  prototypeWindow.Wordmark = function Wordmark({ size = 26, mono = false }) {
    return (
      <span style={{ font: '700 ' + size + 'px/1 var(--font-serif)', color: mono ? 'var(--white)' : 'var(--ink-900)', letterSpacing: '-.01em', whiteSpace: 'nowrap' }}>
        <span style={{ color: mono ? 'var(--white)' : 'var(--brand)' }}>앞서</span>가게
      </span>
    );
  };

})();

