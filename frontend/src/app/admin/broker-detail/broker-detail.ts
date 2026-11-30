import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, of, switchMap } from 'rxjs';

import { AdminApiService } from '../../core/api/admin-api.service';
import { BrokerApiService } from '../../core/api/broker-api.service';
import { PropertyCard } from '../../shared/models/property.model';
import { BrokerDetail } from '../../shared/models/broker.model';

/** Detalhe de um corretor: dados cadastrais e carteira de imóveis. */
@Component({
  selector: 'tn-admin-broker-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, DatePipe],
  templateUrl: './broker-detail.html',
  styleUrls: ['../shared/admin-detalhe.css', './broker-detail.css'],
})
export class BrokerDetailPage {
  private readonly api = inject(BrokerApiService);
  private readonly adminApi = inject(AdminApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly excluindo = signal(false);

  readonly corretor = toSignal(
    this.route.paramMap.pipe(
      switchMap((pm) => this.api.detalhe(pm.get('id')!).pipe(catchError(() => of(null as BrokerDetail | null)))),
    ),
    { initialValue: null as BrokerDetail | null },
  );

  /** Imóveis (qualquer situação) cujo corretor responsável é este — FK imovel.corretor_id. */
  readonly imoveis = toSignal(
    this.route.paramMap.pipe(
      switchMap((pm) => this.api.detalhe(pm.get('id')!).pipe(
        switchMap((c) => this.adminApi.imoveis({ corretor: c.slug, limite: 500 })),
        catchError(() => of([] as PropertyCard[])),
      )),
    ),
    { initialValue: [] as PropertyCard[] },
  );

  excluir(): void {
    const c = this.corretor();
    if (!c) {
      return;
    }
    const confirmado = typeof window !== 'undefined'
      && window.confirm(`Excluir "${c.nome}" da equipe de corretores? Essa ação não pode ser desfeita.`);
    if (!confirmado) {
      return;
    }
    this.excluindo.set(true);
    this.api.excluir(c.id).subscribe({
      next: () => this.router.navigateByUrl('/admin/corretores'),
      error: (resposta) => {
        this.excluindo.set(false);
        if (typeof window !== 'undefined') {
          // 409 do backend explica o motivo (ex.: imóveis vinculados ao corretor).
          window.alert(resposta?.error?.erro ?? 'Não foi possível excluir este corretor. Ele pode ter imóveis vinculados.');
        }
      },
    });
  }
}
