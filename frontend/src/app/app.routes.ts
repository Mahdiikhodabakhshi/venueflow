import { Routes } from '@angular/router';
import { requireRole } from './auth/role.guard';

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
    canActivate: [requireRole('ADMIN')],
    loadComponent: () =>
      import('./features/events/pages/event-create/event-create.page').then((m) => m.EventCreatePage),
  },
  {
    path: 'events/:id',
    title: 'Event details · VenueFlow',
    loadComponent: () =>
      import('./features/events/pages/event-detail/event-detail.page').then((m) => m.EventDetailPage),
  },
  {
    path: 'reservations',
    title: 'My reservations · VenueFlow',
    canActivate: [requireRole('CUSTOMER')],
    loadComponent: () =>
      import('./features/reservations/pages/my-reservations/my-reservations.page').then(
        (m) => m.MyReservationsPage,
      ),
  },
  {
    path: 'reservations/:reference',
    title: 'Reservation summary · VenueFlow',
    canActivate: [requireRole('CUSTOMER')],
    loadComponent: () =>
      import('./features/reservations/pages/reservation-lookup/reservation-lookup.page').then(
        (m) => m.ReservationLookupPage,
      ),
  },
  {
    path: 'access-denied',
    title: 'Access unavailable · VenueFlow',
    loadComponent: () =>
      import('./shared/access-denied.page').then((m) => m.AccessDeniedPage),
  },
  { path: '**', redirectTo: 'events' },
];
