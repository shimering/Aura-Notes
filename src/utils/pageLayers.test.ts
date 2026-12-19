import { expect, it } from 'vitest';
import { inkRank, layerRanks, stepLayers, type LayerItem } from './pageLayers';

function item(rank: number, selected: boolean, ...keys: string[]): LayerItem {
  return { rank, selected, keys };
}

it('steps a grouped drawing and adjacent selected objects past one neighbour together', () => {
  const stack = [
    item(35, false, 'arrow:a'), item(0, true, 'object:table'),
    item(-11, false, 'object:image'), item(30, true, 'ink:a', 'ink:b'),
  ];
  expect(stepLayers(stack, 'front')).toEqual(['object:image', 'arrow:a', 'object:table', 'ink:a', 'ink:b']);
  expect(stepLayers(stack, 'back')).toEqual(['object:table', 'ink:a', 'ink:b', 'object:image', 'arrow:a']);
});

it('steps disjoint selections independently and stops at the boundary', () => {
  const stack = [item(1, true, 'a'), item(2, false, 'b'), item(3, true, 'c'), item(4, false, 'd')];
  expect(stepLayers(stack, 'front')).toEqual(['b', 'a', 'd', 'c']);
  expect(stepLayers(stack, 'back')).toEqual(['a', 'c', 'b', 'd']);
  expect(stepLayers(stack.slice(0, 2), 'back')).toBeNull();
  expect(stepLayers(stack.slice(1, 3), 'front')).toBeNull();
});

it('keeps partially erased strokes at their original depth', () => {
  const ranks = layerRanks(['object:photo', 'ink:line', 'arrow:connector']);
  expect(inkRank({ id: 'line~e24', width: 4, points: [], tool: 'pen', color: 'red' }, ranks))
    .toBe(ranks.get('ink:line'));
});
