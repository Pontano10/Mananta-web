import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';

@Component({
  selector: 'mn-sin-permiso',
  imports: [RouterLink, TranslatePipe],
  templateUrl: './sin-permiso.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SinPermisoPagina {}
