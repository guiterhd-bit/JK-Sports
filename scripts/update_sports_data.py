#!/usr/bin/env python3
"""Build public standings/highlight indexes for JK Sports.
Standings require FOOTBALL_DATA_TOKEN. Highlights use public YouTube Atom feeds.
"""
import json, os, urllib.request, urllib.error, xml.etree.ElementTree as ET
from datetime import datetime, timezone, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'data'
DATA.mkdir(exist_ok=True)
NOW = datetime.now(timezone.utc)
STAMP = NOW.strftime('%Y-%m-%d %H:%M UTC')

COMPETITIONS = [
    ('PL', 'Ngoại hạng Anh'), ('CL', 'Champions League'), ('EL', 'Europa League'),
    ('PD', 'La Liga'), ('SA', 'Serie A'), ('BL1', 'Bundesliga'), ('FL1', 'Ligue 1'),
    ('VIE', 'V-League'),
]
CHANNELS = [
    ('Ngoại hạng Anh', 'UCG5qGWdu8nIRZqJ_GgDwQ-w'),
    ('Champions League / UEFA', 'UCyGa1YEx9ST66rYrJTGIKOw'),
    ('La Liga', 'UCTv-XvfzLX3i4IGWAm4sbmA'),
    ('Serie A', 'UCBJeMCIeLQos7wacox4hmLQ'),
    ('Bundesliga', 'UC6UL29enLNe4mqwTfAyeNuw'),
    ('Ligue 1', 'UCQsH5XtIc9hONE1BQjucM0g'),
]
ATOM = '{http://www.w3.org/2005/Atom}'
YT = '{http://www.youtube.com/xml/schemas/2015}'


def request_json(url, headers=None):
    req = urllib.request.Request(url, headers={'User-Agent': 'JK-Sports-DataBot/1.0', **(headers or {})})
    with urllib.request.urlopen(req, timeout=25) as res:
        return json.loads(res.read().decode('utf-8'))


def update_standings():
    token = os.getenv('FOOTBALL_DATA_TOKEN', '').strip()
    path = DATA / 'standings.json'
    if not token:
        print('FOOTBALL_DATA_TOKEN missing; preserve current standings.json')
        return
    old = json.loads(path.read_text('utf-8')) if path.exists() else {'competitions': []}
    current = []
    for code, label in COMPETITIONS:
        try:
            payload = request_json(f'https://api.football-data.org/v4/competitions/{code}/standings', {'X-Auth-Token': token})
            table = next((x.get('table', []) for x in payload.get('standings', []) if x.get('type') == 'TOTAL'), [])
            if not table:
                table = payload.get('standings', [{}])[0].get('table', []) if payload.get('standings') else []
            if not table:
                continue
            season = payload.get('season') or {}
            season_label = str(season.get('startDate', ''))[:4]
            end_year = str(season.get('endDate', ''))[:4]
            season_label = f'{season_label}/{end_year[-2:]}' if season_label and end_year else season_label
            rows = []
            for item in table:
                team = item.get('team') or {}
                rows.append({
                    'position': item.get('position', len(rows) + 1), 'team': team.get('shortName') or team.get('name') or '—',
                    'crest': team.get('crest') or '', 'playedGames': item.get('playedGames', 0),
                    'won': item.get('won', 0), 'draw': item.get('draw', 0), 'lost': item.get('lost', 0),
                    'goalsFor': item.get('goalsFor', 0), 'goalsAgainst': item.get('goalsAgainst', 0),
                    'goalDifference': item.get('goalDifference', 0), 'points': item.get('points', 0),
                })
            current.append({'code': code, 'name': label, 'season': season_label, 'standings': rows})
            print(f'{code}: {len(rows)} teams')
        except Exception as exc:
            print(f'{code}: skipped ({exc})')
    # Không ghi đè dữ liệu tốt bằng file rỗng nếu API tạm lỗi hoặc mã giải không có trong gói.
    if current:
        path.write_text(json.dumps({'updatedAt': STAMP, 'competitions': current}, ensure_ascii=False, indent=2) + '\n', 'utf-8')
    elif not path.exists():
        path.write_text(json.dumps({'updatedAt': STAMP, 'competitions': []}, ensure_ascii=False, indent=2) + '\n', 'utf-8')


def update_highlights():
    videos, seen = [], set()
    cutoff = NOW - timedelta(days=10)
    for league, channel_id in CHANNELS:
        url = f'https://www.youtube.com/feeds/videos.xml?channel_id={channel_id}'
        try:
            req = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0 JK-Sports'})
            with urllib.request.urlopen(req, timeout=20) as res:
                root = ET.fromstring(res.read())
            for entry in root.findall(ATOM + 'entry'):
                title = (entry.findtext(ATOM + 'title') or '').strip()
                video_id = (entry.findtext(YT + 'videoId') or '').strip()
                published = (entry.findtext(ATOM + 'published') or '').strip()
                if not video_id or video_id in seen:
                    continue
                low = title.casefold()
                # Chỉ lấy video recap/highlights, tránh tin tức, phỏng vấn và nội dung ngoài trận.
                if not any(word in low for word in ('highlight', 'highlights', 'resumen', 'resúmenes', 'all goals', 'extended highlights', 'matchday')):
                    continue
                try:
                    pub_dt = datetime.fromisoformat(published.replace('Z', '+00:00'))
                    if pub_dt < cutoff:
                        continue
                except Exception:
                    pass
                seen.add(video_id)
                videos.append({
                    'title': title, 'league': league,
                    'url': f'https://www.youtube.com/watch?v={video_id}',
                    'thumbnail': f'https://i.ytimg.com/vi/{video_id}/hqdefault.jpg',
                    'publishedAt': published,
                })
        except Exception as exc:
            print(f'RSS {league}: skipped ({exc})')
    videos.sort(key=lambda x: x.get('publishedAt', ''), reverse=True)
    # Giữ tối đa 100 video mới nhất, chỉ link video gốc trên YouTube.
    out = DATA / 'highlights.json'
    if videos or not out.exists():
        out.write_text(json.dumps({'updatedAt': STAMP, 'videos': videos[:100]}, ensure_ascii=False, indent=2) + '\n', 'utf-8')
    else:
        print('No new RSS items; preserve existing highlights.json')
    print(f'Highlights: {min(len(videos), 100)} videos')


if __name__ == '__main__':
    update_standings()
    update_highlights()
