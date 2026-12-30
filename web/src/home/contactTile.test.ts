import { describe, expect, it } from 'vitest';
import { dialAddress } from './contactTile';

describe('contact tile address', () => {
  it('keeps only what a phone needs and picks the first number', () => {
    const c = { details: [{ kind: 'email' as const, value: 'not a number' }, { kind: 'phone' as const, value: '+1 (555) 010-0100 ext. 2' }] };
    expect(dialAddress(c, 'call')).toBe('tel:+155501001002');
    expect(dialAddress(c, 'text')).toBe('sms:+155501001002');
  });
  it('gives nothing when there is no number', () => {
    expect(dialAddress({ details: [{ kind: 'phone' as const, value: 'ask at the desk' }] }, 'call')).toBe('');
    expect(dialAddress({ details: [] }, 'text')).toBe('');
  });
});
