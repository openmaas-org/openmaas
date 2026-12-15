{{/* Chart name. */}}
{{- define "maas.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{/* Release-scoped full name. */}}
{{- define "maas.fullname" -}}
{{- if .Values.fullnameOverride -}}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- $name := include "maas.name" . -}}
{{- if contains $name .Release.Name -}}
{{- .Release.Name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}
{{- end -}}

{{/* Common labels. */}}
{{- define "maas.labels" -}}
app.kubernetes.io/name: {{ include "maas.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version }}
{{- end -}}

{{/* Selector labels for a component. */}}
{{- define "maas.selectorLabels" -}}
app.kubernetes.io/name: {{ include "maas.name" .root }}
app.kubernetes.io/instance: {{ .root.Release.Name }}
app.kubernetes.io/component: {{ .component }}
{{- end -}}

{{/* Image reference: registry/repository:tag. */}}
{{- define "maas.image" -}}
{{- $registry := .root.Values.global.imageRegistry -}}
{{- $tag := .image.tag | default .tag | default .root.Values.global.imageTag -}}
{{- if $registry -}}
{{- printf "%s/%s:%s" $registry .image.repository $tag -}}
{{- else -}}
{{- printf "%s:%s" .image.repository $tag -}}
{{- end -}}
{{- end -}}

{{/* Secret name: external or chart-managed. */}}
{{- define "maas.secretName" -}}
{{- if .Values.secrets.existingSecret -}}
{{- .Values.secrets.existingSecret -}}
{{- else -}}
{{- printf "%s-secrets" (include "maas.fullname" .) -}}
{{- end -}}
{{- end -}}

{{/* Infrastructure host helpers (allow external override). */}}
{{- define "maas.postgresHost" -}}
{{- default (printf "%s-postgres" (include "maas.fullname" .)) .Values.global.externalPostgresHost -}}
{{- end -}}
{{- define "maas.redisHost" -}}
{{- default (printf "%s-redis" (include "maas.fullname" .)) .Values.global.externalRedisHost -}}
{{- end -}}
{{- define "maas.minioHost" -}}
{{- default (printf "%s-minio" (include "maas.fullname" .)) .Values.global.externalMinioHost -}}
{{- end -}}
{{- define "maas.nacosHost" -}}
{{- default (printf "%s-nacos" (include "maas.fullname" .)) .Values.global.externalNacosHost -}}
{{- end -}}
