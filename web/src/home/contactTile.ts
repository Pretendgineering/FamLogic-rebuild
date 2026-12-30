// What the Contact tile dials. Only a phone number the contact holds right now is used, and only its digits and
// the few characters a phone needs are kept, so a typed note in the field can never become part of the address.
import type { Contact } from '../api/client';

const clean = (v: string) => v.replace(/[^\d+*#,;]/g, '');

export function dialAddress(c: Pick<Contact, 'details'>, action: 'call' | 'text'): string {
  const phone = c.details.find((d) => d.kind === 'phone' && /\d/.test(d.value));
  if (!phone) return '';
  return `${action === 'text' ? 'sms' : 'tel'}:${clean(phone.value)}`;
}
