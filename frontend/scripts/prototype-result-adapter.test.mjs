import { test } from 'vitest'
import assert from 'node:assert/strict'
import React from 'react'
import ts from 'typescript'
import { applyResultReport } from './prototype-result-adapter.mjs'

const fixture = `
  const keepHelper = () => 17;
  prototypeWindow.SimReport = function SimReport() { return 'old demo'; };
  prototypeWindow.ResultScreen = function ResultScreen() { return keepHelper(); };
`

test('재생성한 SimReport도 실제 리포트 컴포넌트를 사용하고 편집 콜백을 전달한다', () => {
  const source = applyResultReport(fixture)
  const js = ts.transpile(source, { jsx: ts.JsxEmit.React, target: ts.ScriptTarget.ES2022 })
  const screens = {}
  const component = () => null
  const onEdit = () => 'edit'
  new Function('React', 'prototypeWindow', 'PrototypeResultReport', js)(React, screens, component)
  const element = screens.SimReport({ onEdit, hideTopEdit: true, onSave: () => 'fake save' })
  assert.equal(element.type, component)
  assert.equal(element.props.onEdit(), 'edit')
  assert.equal(element.props.hideTopEdit, true)
  assert.equal(element.props.onSave, undefined)
  assert.equal(screens.ResultScreen(), 17)
})

test('모호하거나 달라진 원본 경계는 실패하고 잘못된 화면을 덮어쓰지 않는다', () => {
  assert.throws(() => applyResultReport('nothing to migrate'))
  assert.throws(() =>
    applyResultReport(
      fixture.replace('prototypeWindow.ResultScreen', 'prototypeWindow.ChangedScreen'),
    ),
  )
  assert.throws(() => applyResultReport(fixture + fixture))
})
