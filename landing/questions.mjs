export const questions = [
  {
    id: 'about',
    title: 'What is AsOf?',
    answer: 'AsOf is a balance journal that lives on your phone. When your bank app won’t open, it shows the last balance you saved and when you saved it. Each log keeps up to 30 recorded days, available offline.'
  },
  {
    id: 'offline',
    title: 'Can I check my balance if my bank’s app is down?',
    answer: 'Yes, if you saved one before the outage. Open AsOf to see the amount and the date, with no connection. Your balance may have changed since that entry, so check with your bank for the current amount once it is back.'
  },
  {
    id: 'seal',
    title: 'Can I prove my balance to someone else?',
    answer: 'Not for a real account yet. The Android test app seals each balance it fetches, so anyone you show it to can check it wasn’t edited later. It works with test accounts only. The seal is made by your phone, so it is not your bank’s signature. The whitepaper lists what it cannot prove.',
    link: { path: '/whitepaper', label: 'Read the whitepaper' }
  },
  {
    id: 'bank-access',
    title: 'Does AsOf need my bank login?',
    answer: 'AsOf never asks for your banking password. You approve read-only access with your bank or a connection provider, and the balance is saved on your phone. You can’t type a balance in, because then nobody could trust it. Today only test accounts connect.'
  },
  {
    id: 'history',
    title: 'What happens if a day is missed or fetched twice?',
    answer: 'Missed days stay blank. A second reading on the same UTC day replaces the first in your history, and the sealed log keeps both. Each account keeps its latest 30 recorded days.'
  },
  {
    id: 'privacy',
    title: 'Where is my balance history stored?',
    answer: 'AsOf encrypts your profile and balance history on your phone. There is no cloud backup. Uninstalling the app erases your entries, and losing the phone can mean losing the journal. This website uses no analytics or advertising cookies.',
    link: { path: '/privacy', label: 'Read the demo privacy notice' }
  },
  {
    id: 'demo',
    title: 'Can I try AsOf in a browser?',
    answer: 'Yes. The demo walks you through saving a balance, a bank outage and the seal check, using fictional balances. Reloading resets it. The demo cannot read the journal on your phone.',
    link: { path: '/demo', label: 'Open the browser demo' }
  },
  {
    id: 'waitlist-privacy',
    title: 'What happens when I join the waitlist?',
    answer: 'You get a number in signup order. Entering the same email again shows the same number. We store your email, signup date and waitlist number in Supabase for Android and iPhone launch updates. We can’t see your journal or bank details.'
  },
  {
    id: 'iphone',
    title: 'Is AsOf available for iPhone?',
    answer: 'The iPhone app is in development for iOS 17 and later. We’ll email you when it launches.'
  },
  {
    id: 'android',
    title: 'When can I get AsOf for Android?',
    answer: 'We’ll email you when AsOf launches for Android. You’ll need Android 11 or later and a screen lock.'
  }
];
