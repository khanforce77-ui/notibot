// Pairing keys for app 1.1 and later.
//
// The receiving phone makes a random receiver key and never shows it. The sending
// phone only ever gets the send key, a one-way hash of it. So whoever learns a send
// key (or guesses the short code that leads to it) can send to that phone, but can
// never register as a receiver and read someone's notifications.
import { createHash } from 'node:crypto';

const RECEIVER_KEY = /^[A-Za-z0-9_-]{32,64}$/;
const SEND_KEY = /^s_[A-Za-z0-9_-]{43}$/;

export const isReceiverKey = (k) => typeof k === 'string' && RECEIVER_KEY.test(k);
export const isSendKey = (k) => typeof k === 'string' && SEND_KEY.test(k.trim());

export function sendKeyFor(receiverKey) {
  return 's_' + createHash('sha256').update(receiverKey).digest('base64url');
}
