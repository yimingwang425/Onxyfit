/** Allergen codes understood by the backend (see the Allergen enum). */
export const ALLERGEN_OPTIONS: { value: string; label: string }[] = [
  { value: 'PEANUT', label: 'Peanuts' },
  { value: 'TREE_NUT', label: 'Tree nuts' },
  { value: 'DAIRY', label: 'Dairy' },
  { value: 'EGG', label: 'Eggs' },
  { value: 'FISH', label: 'Fish' },
  { value: 'SHELLFISH', label: 'Shellfish' },
  { value: 'SOY', label: 'Soy' },
  { value: 'GLUTEN', label: 'Gluten' },
  { value: 'SESAME', label: 'Sesame' },
];

/** 'PEANUT,DAIRY' -> ['PEANUT', 'DAIRY'] */
export function parseAllergies(value: string | null | undefined): string[] {
  if (!value) return [];
  const known = ALLERGEN_OPTIONS.map(o => o.value);
  return value.split(',').map(v => v.trim().toUpperCase()).filter(v => known.includes(v));
}

/** How much cooking the user is up for; meal plans stay within it. */
export const COOKING_EFFORT_OPTIONS: { value: string; label: string; hint: string }[] = [
  { value: 'MINIMAL', label: 'Barely cook', hint: 'Assemble, boil or microwave' },
  { value: 'SIMPLE', label: 'Keep it simple', hint: 'Quick one-pan meals' },
  { value: 'ENTHUSIAST', label: 'Happy to cook', hint: 'Proper recipes are fine' },
];
