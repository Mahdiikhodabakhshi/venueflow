import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { EventStatus } from '../../models/event.model';

@Component({
  selector: 'app-event-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span class="badge" [class]="'badge status-' + status().toLowerCase()">
      <span class="dot" aria-hidden="true"></span>
      {{ status() }}
    </span>
  `,
  styleUrl: './event-status-badge.component.scss',
})
export class EventStatusBadgeComponent {
  readonly status = input.required<EventStatus>();
}
