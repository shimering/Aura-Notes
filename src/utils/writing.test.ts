import { it, expect } from 'vitest';
import { defaultWriting, refineInk } from './writing';
import { selectStrokeIds } from './inkSelection';

const pt = (x: number, y: number) => ({x,y,pressure:.6,time:1});
const snap = {...defaultWriting, shapes:true};

it('keeps raw ink by default and smooths only interior jitter on request', () => {
  const path = [pt(0,0), pt(10,2), pt(20,0)];
  expect(refineInk(path, defaultWriting)).toBe(path);
  expect(refineInk(path, {...defaultWriting,smoothing:true})).toEqual([path[0],pt(10,1),path[2]]);
  expect(path[1].y).toBe(2);
});

it('straightens long lines without converting small letters or retraced ink', () => {
  const path = [pt(0,0),pt(30,1),pt(70,0)];
  expect(refineInk(path,snap)).toEqual([path[0],path[2]]);
  expect(refineInk([pt(0,0),pt(10,1),pt(20,0)],snap)).toHaveLength(3);
  expect(refineInk([...path,pt(30,1),pt(70,0)],snap)).toHaveLength(5);
});

it('closes single-loop ovals but ignores open arcs', () => {
  const path = Array.from({length:33},(_,i)=>pt(60*Math.cos(i*Math.PI/16),32*Math.sin(i*Math.PI/16)));
  const oval = refineInk(path,snap);
  expect(oval).toHaveLength(65);
  expect(oval[64].y).toBeCloseTo(oval[0].y);
  expect(refineInk(path.slice(0,24),snap)).toHaveLength(24);
});

it('squares a wobbly box drawn from mid-edge without modifying the source', () => {
  const box = [pt(45,1),pt(100,0),pt(99,60),pt(0,59),pt(1,0),pt(44,1)];
  const result = refineInk(box,snap);
  expect(result).toHaveLength(8);
  expect(result[0]).toEqual(result[7]);
  expect(new Set(result.map(p => Math.round(p.x))).size).toBe(2);
  expect(new Set(result.map(p => Math.round(p.y))).size).toBe(2);
  expect(box[1]).toEqual(pt(100,0));
});

it('keeps triangle corners sharp and rejects open or retraced polygons', () => {
  const triangle = [pt(0,0),pt(50,2),pt(100,0),pt(50,80),pt(1,2)];
  const result = refineInk(triangle,snap);
  expect(result).toHaveLength(6);
  expect(result[1]).toEqual(result[2]);
  const open = triangle.slice(0,4);
  expect(refineInk(open,snap)).toBe(open);
  const twice = [...triangle,...triangle];
  expect(refineInk(twice,snap)).toBe(twice);
});

it('can exclude crossing strokes even across a concave lasso', () => {
  const points = [pt(0,0),pt(10,0),pt(10,10),pt(5,4),pt(0,10)];
  const region = {mode:'lasso' as const,points,start:points[0],end:points[4]};
  const stroke = {tool:'pen' as const,color:'#000',width:1,id:'a',points:[pt(1,7),pt(9,7)]};
  const inside = {...stroke,id:'b',points:[pt(1,2),pt(9,2)]};
  expect(selectStrokeIds([stroke,inside],region)).toEqual(['a','b']);
  expect(selectStrokeIds([stroke,inside],region,true)).toEqual(['b']);
});

function traced(vertices: number[][], steps = 18) {
  return vertices.slice(1).flatMap(([x,y], i) => Array.from({length:steps}, (_,j) => {
    const [a,b] = vertices[i];
    const t = j/steps;
    const k = i*steps+j;
    return pt(a+(x-a)*t+1.5*Math.sin(k*1.7), b+(y-b)*t+1.8*Math.sin(k*2.4));
  }));
}

it('recognizes a shaky rectangle despite a short gap and uneven sample density', () => {
  const path = traced([[0,0],[120,4],[117,69],[2,66],[1,10]], 30);
  path.splice(40,0,...Array(35).fill(path[40]));
  expect(refineInk(path,snap)).toHaveLength(8);
});

it('recognizes an imperfect triangle with a slightly overshot corner', () => {
  const path = traced([[2,0],[103,3],[45,76],[0,1],[-4,-3]], 15);
  expect(refineInk(path,snap)).toHaveLength(6);
});

it('recognizes a tilted oval with a small closing gap and preserves its tilt', () => {
  const path = Array.from({length:100},(_,i)=>{
    const angle = i*.059;
    const x = 82*Math.cos(angle), y = 32*Math.sin(angle);
    return pt(.8*x-.6*y+Math.sin(i),.6*x+.8*y+Math.cos(i));
  });
  const result = refineInk(path,snap);
  expect(result).toHaveLength(65);
  expect(result.reduce((sum,p)=>sum+p.x*p.y,0)/65).toBeGreaterThan(900);
});

it('rounds a near circle with an isolated bump and leaves an open C alone', () => {
  const path = Array.from({length:120},(_,i)=>{
    const a = i*.052;
    return pt((i===15?61:49)*Math.cos(a),46*Math.sin(a)+Math.sin(i));
  });
  const circle = refineInk(path,snap);
  expect(circle).toHaveLength(65);
  const span = (ns:number[]) => Math.max(...ns)-Math.min(...ns);
  expect(span(circle.map(p=>p.x))).toBeCloseTo(span(circle.map(p=>p.y)),1);
  const open = path.slice(0,88);
  expect(refineInk(open,snap)).toBe(open);
});

it('straightens a shaky line while preserving a handwritten zigzag', () => {
  const path = traced([[0,0],[150,7]],80);
  expect(refineInk(path,snap)).toHaveLength(2);
  const zigzag = traced([[0,0],[40,40],[80,0],[120,40],[160,0]]);
  expect(refineInk(zigzag,snap)).toBe(zigzag);
});
