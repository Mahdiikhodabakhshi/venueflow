import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'events' },
  {
    path: 'events',
    title: 'Events · VenueFlow',
    loadComponent: () =>
      import('./features/events/pages/event-list/event-list.page').then((m) => m.EventListPage),
  },
  {
    path: 'events/new',
    title: 'Create event · VenueFlow',
    loadComponent: () =>
      import('./features/events/pages/event-create/event-create.page').then((m) => m.EventCreatePage),
  },
  {
    path: 'events/:id',
    title: 'Event details · VenueFlow',
    loadComponent: () =>
      import('./features/events/pages/event-detail/event-detail.page').then((m) => m.EventDetailPage),
  },
  { path: '**', redirectTo: 'events' },
];
