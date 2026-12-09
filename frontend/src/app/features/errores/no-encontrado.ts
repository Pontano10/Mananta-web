import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TranslatePipe } from '@ngx-translate/core';

@Component({
  selector: 'mn-no-encontrado',
  imports: [RouterLink, TranslatePipe],
  templateUrl: './no-encontrado.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NoEncontradoPagina {}
