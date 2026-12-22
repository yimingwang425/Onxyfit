"""
The food search in the app works on the phone, from a copy of the nutrition table with Chinese names.
Run this after changing data/nutrition_table.csv; tests/test_food_swap.py fails when the copy is out of date.

    python export_foods.py
"""
import csv
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
TARGET = os.path.join(HERE, '..', 'mobile', 'app', 'src', 'assets', 'foods.json')


def rows():
    """[name, Chinese names separated by |, kcal, protein, carb, fat], per 100 g."""
    with open(os.path.join(HERE, 'data', 'nutrition_table.csv'), encoding='utf-8') as f:
        return [[r['name'].strip().lower(), r['zh'], *(float(r[k + '_per_100g']) for k in ('kcal', 'protein', 'carb', 'fat'))]
                for r in csv.DictReader(f)]


def content():
    return '[\n' + ',\n'.join(json.dumps(r, ensure_ascii=False) for r in rows()) + '\n]\n'


if __name__ == '__main__':
    with open(TARGET, 'w', encoding='utf-8') as f:
        f.write(content())
    print(len(rows()), 'foods written')
