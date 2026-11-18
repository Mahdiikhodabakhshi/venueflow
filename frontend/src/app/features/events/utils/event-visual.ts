import { EventDto } from '../models/event.model';

export const FALLBACK_EVENT_IMAGE = '/assets/events/event-fallback.svg';

const HERO_DEFAULT_IMAGE = '/assets/events/event-jazz-rooftop.jpg';

const SUPPORTING_IMAGES = [
  '/assets/events/event-concert-lights.jpg',
  '/assets/events/event-comedy-stage.jpg',
  '/assets/events/event-candlelight-strings.jpg',
  '/assets/events/event-festival-crowd.jpg',
  '/assets/events/event-immersive-art.jpg',
  '/assets/events/event-sunset-terrace.jpg',
] as const;

const KEYWORD_IMAGE_MAP: ReadonlyArray<{ keywords: readonly string[]; src: string }> = [
  {
    keywords: ['jazz', 'rooftop', 'quartet', 'blues', 'swing'],
    src: '/assets/events/event-jazz-rooftop.jpg',
  },
  {
    keywords: ['beat', 'midnight', 'dj', 'electronic', 'concert', 'club', 'live'],
    src: '/assets/events/event-concert-lights.jpg',
  },
  {
    keywords: ['stand-up', 'comedy', 'theatre', 'theater', 'spoken', 'improv', 'stage'],
    src: '/assets/events/event-comedy-stage.jpg',
  },
  {
    keywords: ['candlelight', 'vivaldi', 'classical', 'symphony', 'chamber', 'strings', 'orchestra'],
    src: '/assets/events/event-candlelight-strings.jpg',
  },
  {
    keywords: ['festival', 'indie', 'summit', 'conference', 'rock', 'arena', 'tour'],
    src: '/assets/events/event-festival-crowd.jpg',
  },
  {
    keywords: ['immersive', 'van gogh', 'art', 'exhibition', 'gallery', 'workshop', 'museum'],
    src: '/assets/events/event-immersive-art.jpg',
  },
  {
    keywords: ['sunset', 'terrace', 'session', 'lounge', 'acoustic', 'cocktail'],
    src: '/assets/events/event-sunset-terrace.jpg',
  },
];

export interface EventVisual {
  src: string;
  fallback: string;
  alt: string;
}

export function resolveEventImage(event: EventDto, preferHero = false): EventVisual {
  const customUrl = event.imageUrl?.trim();
  const alt = `${event.title} at ${event.venueName}`;

  if (customUrl) {
    return {
      src: customUrl,
      fallback: FALLBACK_EVENT_IMAGE,
      alt,
    };
  }

  const haystack = `${event.title} ${event.venueName} ${event.description ?? ''}`.toLowerCase();
  for (const entry of KEYWORD_IMAGE_MAP) {
    if (entry.keywords.some((kw) => haystack.includes(kw))) {
      return {
        src: entry.src,
        fallback: FALLBACK_EVENT_IMAGE,
        alt,
      };
    }
  }

  if (preferHero) {
    return {
      src: HERO_DEFAULT_IMAGE,
      fallback: FALLBACK_EVENT_IMAGE,
      alt,
    };
  }

  const index = Math.abs(event.id) % SUPPORTING_IMAGES.length;
  return {
    src: SUPPORTING_IMAGES[index],
    fallback: FALLBACK_EVENT_IMAGE,
    alt,
  };
}

export function remainingSeats(event: EventDto): number {
  if (typeof event.remainingCapacity === 'number') {
    return Math.max(0, event.remainingCapacity);
  }
  return Math.max(0, event.capacity - (event.reservedQuantity ?? 0));
}

export function isEventStarted(event: EventDto, nowMs = Date.now()): boolean {
  const startMs = new Date(event.startsAt).getTime();
  return !Number.isNaN(startMs) && startMs <= nowMs;
}

export function isEventSoldOut(event: EventDto): boolean {
  return remainingSeats(event) <= 0;
}

export function isEventBookable(event: EventDto, nowMs = Date.now()): boolean {
  return event.status === 'PUBLISHED' && !isEventStarted(event, nowMs) && !isEventSoldOut(event);
}

export function formatAvailabilityBadge(event: EventDto, nowMs = Date.now()): string {
  if (event.status !== 'PUBLISHED') {
    return `${event.capacity} seats · ${event.status}`;
  }
  if (isEventStarted(event, nowMs)) {
    return 'Booking closed';
  }
  const remaining = remainingSeats(event);
  if (remaining <= 0) {
    return 'Sold out';
  }
  return `${remaining} of ${event.capacity} seats left`;
}

export function formatCompactAvailability(event: EventDto, nowMs = Date.now()): string {
  if (event.status !== 'PUBLISHED') {
    return event.status;
  }
  if (isEventStarted(event, nowMs)) {
    return 'Closed';
  }
  const remaining = remainingSeats(event);
  if (remaining <= 0) {
    return 'Sold out';
  }
  return `${remaining} seats left`;
}
