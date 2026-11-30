import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, forkJoin, map, of, switchMap } from 'rxjs';

import { AdminApiService } from '../../core/api/admin-api.service';
import { ImovelRelacionamentos, NovoImovel } from '../../shared/models/admin.model';

interface Detalhe {
  dados: NovoImovel;
  rel: ImovelRelacionamentos;
}

/**
 * Detalhe de um imóvel no painel: dados do anúncio e todas as entidades ligadas
 * a ele no banco — corretor responsável, município, proprietários (N:N), leads
 * interessados e galeria de mídias. Aceita o id interno ou o código (URB-000101).
 */
@Component({
  selector: 'tn-admin-property-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, DatePipe, CurrencyPipe, DecimalPipe],
  templateUrl: './property-detail.html',
  styleUrls: ['../shared/admin-detalhe.css', './property-detail.css'],
})
export class PropertyDetailPage {
  private readonly api = inject(AdminApiService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly excluindo = signal(false);
  readonly naoEncontrado = signal(false);

  readonly REGIOES: Record<string, string> = {
    'noroeste-mineiro': 'Minas Gerais — Noroeste mineiro',
    'goias-sudeste': 'Goiás — Sudeste goiano',
    'entorno-df': 'Goiás — Entorno do Distrito Federal',
  };

  readonly EXPOSICOES: Record<string, string> = {
    ENDERECO_COMPLETO: 'Endereço completo público',
    ENDERECO_PARCIAL: 'Endereço parcial (sem número)',
    BAIRRO_MUNICIPIO: 'Bairro e município',
    SOMENTE_MUNICIPIO: 'Somente município',
  };

  readonly FINALIDADES: Record<string, string> = {
    VENDA: 'Venda', LOCACAO: 'Locação', VENDA_LOCACAO: 'Venda ou locação', ARRENDAMENTO: 'Arrendamento rural',
  };

  readonly detalhe = toSignal(
    this.route.paramMap.pipe(
      switchMap((pm) => {
        const id = pm.get('id')!;
        return forkJoin({ dados: this.api.imovelParaEdicao(id), rel: this.api.relacionamentos(id) }).pipe(
          map((d) => d as Detalhe),
          catchError(() => {
            this.naoEncontrado.set(true);
            return of(null as Detalhe | null);
          }),
        );
      }),
    ),
    { initialValue: null as Detalhe | null },
  );

  excluir(): void {
    const d = this.detalhe();
    if (!d) {
      return;
    }
    const im = d.rel.imovel;
    const avisoLeads = d.rel.leads.length
      ? `\n\n${d.rel.leads.length} lead(s) continuarão cadastrados, sem vínculo com o imóvel.`
      : '';
    const confirmado = typeof window !== 'undefined'
      && window.confirm(`Excluir o imóvel ${im.codigo} — "${im.titulo}"? Fotos, vídeos e vínculos com proprietários serão removidos.${avisoLeads}`);
    if (!confirmado) {
      return;
    }
    this.excluindo.set(true);
    this.api.excluir(im.id).subscribe({
      next: () => this.router.navigateByUrl('/admin/imoveis'),
      error: (resposta) => {
        this.excluindo.set(false);
        if (typeof window !== 'undefined') {
          window.alert(resposta?.error?.erro ?? 'Não foi possível excluir este imóvel.');
        }
      },
    });
  }
}
