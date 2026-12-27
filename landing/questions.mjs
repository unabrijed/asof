export const questions = [
  {
    id: 'about',
    title: 'What is AsOf?',
    answer: 'When your bank app won’t open, AsOf lets you check the last balance you saved by hand and when you saved it. Each log keeps up to 30 recorded days on your phone, available offline.'
  },
  {
    id: 'offline',
    title: 'Can I check my balance if my bank’s app is down?',
    answer: 'Yes, if you saved a balance before the outage. Open AsOf on your phone to see the amount and date offline. Your balance may have changed since that entry. Check with your bank for the current amount.'
  },
  {
    id: 'bank-access',
    title: 'Does AsOf need my bank login?',
    answer: 'No. The offline Android app has no internet permission and never asks for your banking password. The separate AsOf Demo app offers optional test connections.'
  },
  {
    id: 'history',
    title: 'What happens if I skip a day or enter a balance twice?',
    answer: 'Skipped days stay blank. A new entry for the same bank log on the same UTC day replaces the previous one. Each log keeps the latest 30 days you actually recorded.'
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
    answer: 'Yes. The browser demo lets you edit a fictional balance and explore 30 days of history for two accounts. Reloading resets your edits. The demo cannot read the journal on your phone.',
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
