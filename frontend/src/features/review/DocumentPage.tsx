import { ChevronLeft, FileText } from 'lucide-react'
import { useMemo, useRef, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { ApiError } from '@/api/client'
import type { ReviewDocument } from '@/api/schemas'
import { PageHeading } from '@/app/PageHeading'
import { ErrorNotice } from '@/components/ErrorNotice'
import { ReviewStatusLabel, StatusLabel } from '@/components/StatusLabel'
import { buttonVariants } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { useI18n } from '@/i18n'
import { useMediaQuery, WIDE_SCREEN } from '@/lib/useMediaQuery'
import { type Evidence, PdfViewer } from '@/pdf/PdfViewer'
import { ClosedReview } from './ClosedReview'
import { DecisionDialog } from './DecisionDialog'
import { buildDocumentView } from './documentView'
import { DraftBar, LeaveGuard } from './DraftBar'
import { EvidenceContext } from './EvidenceContext'
import { FieldGroups } from './FieldGroups'
import { IssueSummary, ProcessingWarnings } from './IssueSummary'
import { LlmData } from './LlmData'
import { ReviewContext } from './ReviewContext'
import { ReviewHistory } from './ReviewHistory'
import { ReviewNotices } from './ReviewNotices'
import { ReviewPanel } from './ReviewPanel'
import { useReview } from './useReview'

/** Cada documento empieza de cero: ni el borrador ni lo enviado pasan de uno a otro. */
export function DocumentPage() {
  const { id = '' } = useParams()
  return <DocumentScreen key={id} id={id} />
}

function DocumentScreen({ id }: { id: string }) {
  const { t } = useI18n()
  const {
    query: { error, isFetching, refetch },
    review,
  } = useReview(id)
  // La última versión conocida, que puede ser más nueva que la de la última carga.
  const data = review?.document
  const from = (useLocation().state as { from?: string } | null)?.from
  const name = data ? (data.processing.fileName ?? t('document.noName')) : t('document.title')
  const notFound = error instanceof ApiError && error.failure.kind === 'problem' && error.failure.problem.status === 404

  return (
    <div className="flex min-h-0 grow flex-col gap-4">
      <div className="flex flex-col gap-x-4 gap-y-1 lg:flex-row lg:items-center">
        <Link
          to={from ?? '/documents'}
          className="-ml-1 flex h-11 shrink-0 items-center gap-1 self-start rounded-md pr-2 text-muted-foreground hover:text-foreground"
        >
          <ChevronLeft aria-hidden className="size-4" />
          {t('nav.documents')}
        </Link>
        <PageHeading title={name} className="min-w-0 text-lg wrap-anywhere sm:text-xl lg:truncate">
          <bdi title={name}>{name}</bdi>
        </PageHeading>
        {data && (
          <div className="flex shrink-0 flex-wrap items-center gap-x-4 gap-y-1 max-lg:pt-1 lg:ml-auto">
            <span className="flex items-center gap-1.5">
              <FileText aria-hidden className="size-4 text-muted-foreground" />
              {t(`documentType.${data.documentType ?? 'none'}`)}
            </span>
            <StatusLabel status={data.status} />
            <ReviewStatusLabel status={data.review.status} />
          </div>
        )}
      </div>
      {error && !data && (
        <ErrorNotice
          error={error}
          retrying={isFetching}
          onRetry={() => void refetch()}
          link={
            notFound && (
              <Link to="/documents" className={buttonVariants({ variant: 'outline' })}>
                {t('notFound.link')}
              </Link>
            )
          }
        />
      )}
      {!error && !data && <DocumentSkeleton />}
      {review && (
        <ReviewContext value={review}>
          <ReviewNotices />
          <DocumentWorkspace document={review.document} />
          <DecisionDialog />
          <LeaveGuard />
        </ReviewContext>
      )}
    </div>
  )
}

/** El PDF y los datos: uno al lado del otro o, en pantallas estrechas, en dos pestañas. */
function DocumentWorkspace({ document }: { document: ReviewDocument }) {
  const { t } = useI18n()
  const wide = useMediaQuery(WIDE_SCREEN)
  const [tab, setTab] = useState<'data' | 'pdf'>('data')
  const [evidence, setEvidence] = useState<{ path: string; target: Evidence } | null>(null)
  const origin = useRef<HTMLElement | null>(null)
  const [canReturn, setCanReturn] = useState(false)

  const context = useMemo(
    () => ({
      active: evidence?.path ?? null,
      show(path: string, target: Evidence, button: HTMLElement) {
        origin.current = button
        setEvidence({ path, target })
        setCanReturn(true)
        setTab('pdf')
      },
    }),
    [evidence],
  )

  function returnToField() {
    setCanReturn(false)
    setTab('data')
    // Cuando la pestaña ya se ve: un elemento oculto no puede recibir el foco.
    requestAnimationFrame(() => {
      origin.current?.focus({ preventScroll: true })
      origin.current?.scrollIntoView({ block: 'center' })
    })
  }

  const viewer = (
    <PdfViewer
      url={`/api/documents/${encodeURIComponent(document.id)}/content`}
      evidence={evidence?.target ?? null}
      onBack={!wide && canReturn ? returnToField : undefined}
    />
  )
  const data = (
    <EvidenceContext value={context}>
      <DocumentData document={document} />
    </EvidenceContext>
  )

  if (wide) {
    return (
      <>
        <div className="grid min-h-0 grow grid-cols-[55fr_45fr] gap-5">
          {viewer}
          {/* Sitio para el contorno del foco y la sombra, que el desplazamiento recortaría. */}
          <section
            aria-label={t('document.data')}
            // oxlint-disable-next-line jsx-a11y/no-noninteractive-tabindex -- para desplazarla con el teclado.
            tabIndex={0}
            className="min-h-0 overflow-y-auto pr-2 pb-px -outline-offset-2"
          >
            {data}
          </section>
        </div>
        <DraftBar />
      </>
    )
  }
  return (
    <Tabs
      value={tab}
      onValueChange={(next: 'data' | 'pdf') => {
        setTab(next)
        setCanReturn(false)
      }}
    >
      <TabsList aria-label={t('document.tabs')} className="sticky top-0 z-10 -mx-4 border-b bg-background px-4 pt-2">
        <TabsTrigger value="data">{t('document.tab.data')}</TabsTrigger>
        <TabsTrigger value="pdf">{t('document.tab.pdf')}</TabsTrigger>
      </TabsList>
      <TabsContent value="data" keepMounted className="pt-4">
        {data}
        <div className="h-4" />
        <DraftBar />
      </TabsContent>
      <TabsContent value="pdf" keepMounted className="pt-4">
        {viewer}
      </TabsContent>
    </Tabs>
  )
}

function DocumentData({ document }: { document: ReviewDocument }) {
  const view = useMemo(() => buildDocumentView(document), [document])
  const { processing, review, llm } = document
  const type = review.extraction?.type ?? null
  return (
    <div data-slot="document-data" className="flex flex-col gap-4">
      <ClosedReview document={document} />
      {view && type ? <IssueSummary type={type} findings={view.findings} /> : <WithoutData document={document} />}
      <ProcessingWarnings warnings={processing.warnings} />
      {view && <FieldGroups groups={view.groups} currency={view.currency} />}
      <ReviewHistory history={review.history} type={type} />
      <LlmData llm={llm} />
      <ReviewPanel />
    </div>
  )
}

/** Documento del que no se han extraído datos: qué ha pasado y por qué. */
function WithoutData({ document: { outcome, classification } }: { document: ReviewDocument }) {
  const { t } = useI18n()
  if (outcome === 'EXTRACTED') {
    return null
  }
  return (
    <section className="sheet px-4 py-4 sm:px-5">
      <h2 className="type-title text-lg">{t(`outcome.${outcome}.title`)}</h2>
      <p className="mt-1.5 text-muted-foreground">{t(`outcome.${outcome}.detail`)}</p>
      {classification && (
        <>
          <p className="type-label mt-3 text-muted-foreground">{t('document.classification')}</p>
          <p className="wrap-anywhere">
            <bdi>{classification.reason}</bdi>
          </p>
        </>
      )}
    </section>
  )
}

function DocumentSkeleton() {
  const { t } = useI18n()
  return (
    <div role="status" className="grid min-h-0 grow gap-5 lg:grid-cols-[55fr_45fr]">
      <span className="sr-only">{t('document.loading')}</span>
      <div aria-hidden className="sheet hidden flex-col overflow-hidden lg:flex">
        <div className="h-11 border-b" />
        <div className="grow bg-muted p-5">
          <Skeleton className="aspect-[1/1.414] w-full bg-card" />
        </div>
      </div>
      <div aria-hidden className="flex flex-col gap-4 overflow-hidden">
        {[1, 5, 3, 3].map((rows, group) => (
          <div key={group} className="sheet flex flex-col gap-4 p-5">
            {Array.from({ length: rows }, (_, row) => (
              <div key={row} className="flex gap-4">
                <Skeleton className="h-4 w-24" />
                <Skeleton className={row % 2 ? 'h-4 w-1/2' : 'h-4 w-1/3'} />
              </div>
            ))}
          </div>
        ))}
      </div>
    </div>
  )
}
