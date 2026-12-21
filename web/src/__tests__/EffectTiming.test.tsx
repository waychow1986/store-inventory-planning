import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router';
import { EffectTiming } from '../components/EffectTiming';
import type { EffectTiming as Timing } from '../api/types';

const base: Timing = {
  currentVersion: 40,
  nextVersion: 41,
  activeBatch: null,
  schedule: { available: true, nextTriggerAt: '2026-12-22T02:00:00+08:00', description: '每天 02:00 自动计算' },
};

function show(t: Timing, mode: 'preview' | 'saved') {
  render(
    <MemoryRouter>
      <EffectTiming timing={t} mode={mode} />
    </MemoryRouter>,
  );
  return screen.getByRole('region', { name: mode === 'preview' ? '与计算的先后' : '新参数什么时候生效' });
}

it('没有活动批次：写明当前没有批次在计算、确认后的版本与下一次定时计算', () => {
  const r = show(base, 'preview');
  expect(r).toHaveTextContent('当前没有批次在排队或计算中。');
  expect(r).toHaveTextContent('确认后生成参数版本 v41（当前 v40）');
  expect(r).toHaveTextContent('下一次定时计算：2026-12-22 02:00（每天 02:00 自动计算）');
  expect(r).toHaveTextContent('保存参数不会自动开始计算。');
  expect(screen.getByRole('link', { name: '去计算批次' })).toHaveAttribute('href', '/batches');
  expect(r).not.toHaveTextContent('会被跳过');
});

it('有批次在计算：写明批次号、所用版本、不影响这一批，并补跳过的说明（R11）', () => {
  const r = show({ ...base, currentVersion: 41, nextVersion: null, activeBatch: { batchNo: '20261221-03', status: 'RUNNING', paramVersionNo: 40 } }, 'saved');
  expect(r).toHaveTextContent('批次 20261221-03 正在计算，使用参数版本 v40。新参数不影响这一批，从之后新建的批次开始生效。');
  expect(r).toHaveTextContent('新参数版本 v41 从之后新建的第一个计算批次开始生效');
  expect(r).toHaveTextContent('如果到时批次 20261221-03 仍在计算，这次定时计算会被跳过。');
});

it('读不到定时规则：写明暂时无法获取', () => {
  const r = show({ ...base, schedule: { available: false, nextTriggerAt: null, description: '定时规则暂时无法读取' } }, 'preview');
  expect(r).toHaveTextContent('暂时无法获取下一次定时计算时间。');
});
