/** English text, by key. The Chinese file must use the same keys; a key it lacks shows in English. */
export const EN = {
  // tabs
  'tab.today': 'Today',
  'tab.eat': 'Eat',
  'tab.train': 'Train',
  'tab.me': 'Me',

  // meal slots and moods
  'slot.breakfast': 'Breakfast',
  'slot.lunch': 'Lunch',
  'slot.dinner': 'Dinner',
  'slot.snack': 'Snack',
  'mood.Energetic': 'Great',
  'mood.Neutral': 'OK',
  'mood.Tired': 'Tired',
  'mood.Stressed': 'Stressed',

  // home
  'home.morning': 'Good morning, {name}',
  'home.afternoon': 'Good afternoon, {name}',
  'home.evening': 'Good evening, {name}',
  'home.profile': 'Profile',
  'home.ask': 'Log, ask, or change your plan',
  'home.photo': 'Log food with a photo',
  'home.dismiss': 'Dismiss',
  'home.upNext': 'Up next',
  'home.sessionMeta': '{n} exercises · about {min} min',
  'home.workoutDone': 'Done today',
  'home.start': 'Start',
  'home.restDay': 'Rest day',
  'home.restDayNote': 'Recovery is part of the plan',
  'home.ateIt': 'Ate it',
  'home.getPlan': 'Get your plan',
  'home.getPlanNote': 'Meals and training for this week, in a minute',
  'home.feel': 'How do you feel?',
  'home.qaFood': 'Log food',
  'home.qaWeight': 'Weight',
  'home.qaTrain': 'Log workout',
  'home.qaTrained': 'Trained',
  'home.qaShop': 'Groceries',
  'home.foodToday': 'Food today',
  'home.details': 'Details',
  'home.calories': 'Calories',
  'home.protein': 'Protein',
  'home.thisWeek': 'This week',
  'home.progress': 'Progress',
  'home.workouts': 'Workouts',
  'home.weight': 'Weight',
  'home.updating': 'Updating…',
  'home.keepVolume': 'Keep my usual training volume',
  'home.weekdays': 'S,M,T,W,T,F,S',

  // sessions
  'session.Push': 'Push',
  'session.Pull': 'Pull',
  'session.Legs': 'Legs',
  'session.Upper': 'Upper body',
  'session.Lower': 'Lower body',
  'session.FullBody': 'Full body',

  // weight dialog
  'weight.title': 'Log your weight',
  'weight.message': 'Weigh yourself at the same time of day, ideally in the morning. A few weigh-ins a week is enough for your plan to adapt.',

  // common
  'common.cancel': 'Cancel',
  'common.save': 'Save',
  'common.ok': 'OK',
  'common.notSaved': 'Not saved',
  'common.notSavedMessage': 'Could not save that. Please check your connection and try again.',

  // coach intro
  'intro.title': 'Meet your coach',
  'intro.text': 'It knows your plan and your progress. Talk to it in your own words, in any language:',
  'intro.safety': 'Check-ins are saved straight away and can be undone. Changes to meals and training only happen when you confirm.',
  'intro.try': 'Try it',
  'intro.later': 'Later',
  'ability.0.title': 'Log by just saying it',
  'ability.0.example': '80.2 this morning, had oats and two eggs',
  'ability.1.title': 'Ask about your plan and progress',
  'ability.1.example': 'Why are my calories lower this week?',
  'ability.2.title': "Change a meal or this week's training",
  'ability.2.example': 'Swap Wednesday dinner for something without an oven',
  'ability.3.title': 'Tell it about you; it remembers',
  'ability.3.example': 'My knee is sore, go easy on legs this week',

  // settings
  'settings.preferences': 'Preferences',
  'settings.language': 'Language',
  'settings.langSystem': 'Same as phone',
  'settings.langEn': 'English',
  'settings.langZh': '中文',
};

export type Messages = Record<keyof typeof EN, string>;
