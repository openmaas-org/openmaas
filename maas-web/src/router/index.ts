/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

import { createRouter, createWebHistory } from 'vue-router'
import MainLayout from '@/layouts/MainLayout.vue'
import { tt } from '@/utils/i18nText'
import { getToken } from '@/utils/token'

/**
 * 路由表 —— 对照规划文档 §1.2 路由表
 *
 * 左侧单栏布局（MainLayout）为父路由；页面组件全部懒加载；404 重定向首页。
 * 守卫动态设置 document.title（i18n 取词，meta.title 为回退）。
 * meta.queryKey=true：该路由的视图 key 含 query（`$route.fullPath`），query 变化即重挂载，
 * 供列表页把筛选/分页写入 query 后从 query 恢复；未标记则按 `$route.path` 作 key，query 变化不重挂载。
 */
const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { title: '登录', titleKey: 'page.login', public: true }
    },
    {
      path: '/',
      component: MainLayout,
      children: [
        {
          path: '',
          name: 'dashboard',
          component: () => import('@/views/DashboardView.vue'),
          meta: { title: '仪表盘', titleKey: 'page.dashboard' }
        },
        {
          path: 'base-models',
          name: 'baseModels',
          component: () => import('@/views/base-models/BaseModelsView.vue'),
          meta: { title: '基座模型', titleKey: 'page.baseModels' }
        },
        {
          path: 'base-models/:id',
          name: 'baseModelDetail',
          component: () => import('@/views/base-models/BaseModelDetailView.vue'),
          meta: { title: '基座模型详情', titleKey: 'page.baseModelDetail' }
        },
        {
          path: 'pull-tasks',
          name: 'pullTasks',
          component: () => import('@/views/pull-tasks/PullTasksView.vue'),
          meta: { title: '拉取任务', titleKey: 'page.pullTasks' }
        },
        {
          path: 'pull-tasks/:id',
          name: 'pullTaskDetail',
          component: () => import('@/views/pull-tasks/PullTaskDetailView.vue'),
          meta: { title: '任务详情', titleKey: 'page.pullTaskDetail' }
        },
        {
          path: 'datasets',
          name: 'datasets',
          component: () => import('@/views/datasets/DatasetsView.vue'),
          meta: { title: '数据集管理', titleKey: 'nav.dataset' }
        },
        {
          path: 'datasets/:id',
          name: 'datasetDetail',
          component: () => import('@/views/datasets/DatasetDetailView.vue'),
          meta: { title: '数据集详情', titleKey: 'nav.dataset' }
        },
        {
          path: 'datasets/:id/versions/:versionId',
          name: 'datasetVersionDetail',
          component: () => import('@/views/datasets/DatasetVersionDetailView.vue'),
          meta: { title: '版本详情', titleKey: 'nav.dataset' }
        },
        {
          path: 'pipeline',
          name: 'pipelineHome',
          component: () => import('@/views/pipeline/PipelineHomeView.vue'),
          meta: { title: '训推流水线', titleKey: 'nav.pipeline' }
        },
        {
          path: 'pipeline/new',
          name: 'pipelineNew',
          component: () => import('@/views/pipeline/PipelineNewView.vue'),
          meta: { title: '新建流水线', titleKey: 'nav.pipeline' }
        },
        {
          path: 'pipeline/runs',
          name: 'pipelineRuns',
          component: () => import('@/views/pipeline/PipelineRunsView.vue'),
          meta: { title: '流水线运行', titleKey: 'nav.pipeline' }
        },
        {
          path: 'pipeline/runs/:runId',
          name: 'pipelineRunDetail',
          component: () => import('@/views/pipeline/PipelineRunDetailView.vue'),
          meta: { title: '流水线运行详情', titleKey: 'nav.pipeline' }
        },
        {
          path: 'pipeline/cost-centers',
          name: 'pipelineCostCenters',
          component: () => import('@/views/pipeline/PipelineCostCentersView.vue'),
          meta: { title: '成本中心与预算', titleKey: 'nav.pipeline' }
        },
        {
          path: 'pipeline/triggers',
          name: 'pipelineTriggers',
          component: () => import('@/views/pipeline/PipelineTriggersView.vue'),
          meta: { title: '流水线触发器', titleKey: 'nav.pipeline' }
        },
        {
          path: 'pipeline/preflight',
          name: 'pipelinePreflight',
          component: () => import('@/views/pipeline/PipelinePreflightView.vue'),
          meta: { title: '流水线预检', titleKey: 'nav.pipeline' }
        },
        {
          path: 'training',
          name: 'training',
          component: () => import('@/views/training/TrainingView.vue'),
          meta: { title: '训练任务', titleKey: 'nav.training', queryKey: true }
        },
        {
          path: 'training/create',
          name: 'trainingCreate',
          component: () => import('@/views/training/wizard/TrainingWizardView.vue'),
          meta: { title: '创建训练任务', titleKey: 'nav.training', queryKey: true }
        },
        {
          path: 'training/trainers/:id',
          name: 'trainerRecipe',
          component: () => import('@/views/training/TrainerRecipeView.vue'),
          meta: { title: '训练配方详情', titleKey: 'page.trainerRecipe' }
        },
        {
          path: 'training/:id',
          name: 'trainingDetail',
          component: () => import('@/views/training/TrainingDetailView.vue'),
          meta: { title: '训练详情', titleKey: 'nav.training' }
        },
        {
          path: 'artifacts',
          name: 'artifacts',
          component: () => import('@/views/artifacts/ArtifactsView.vue'),
          meta: { title: '模型制品', titleKey: 'nav.artifacts' }
        },
        {
          path: 'artifacts/:id',
          name: 'artifactDetail',
          component: () => import('@/views/artifacts/ArtifactDetailView.vue'),
          meta: { title: '制品详情', titleKey: 'nav.artifacts' }
        },
        {
          path: 'imagegen',
          name: 'imagegen',
          component: () => import('@/views/imagegen/ImageGenView.vue'),
          meta: { title: '图像生成', titleKey: 'nav.imagegen' }
        },
        {
          path: 'translation',
          name: 'translation',
          component: () => import('@/views/translation/TranslationView.vue'),
          meta: { title: '翻译', titleKey: 'nav.translation' }
        },
        {
          path: 'apps/chat',
          name: 'chat',
          component: () => import('@/views/chat/ChatView.vue'),
          meta: { title: '元境对话', titleKey: 'nav.chat' }
        },
        {
          path: 'apps/chat/settings',
          name: 'chatSettings',
          component: () => import('@/views/chat/ChatModelSettingsView.vue'),
          meta: { title: '模型设置', titleKey: 'page.chatSettings' }
        },
        {
          path: 'speech',
          name: 'speechCenter',
          component: () => import('@/views/speech/SpeechCenterView.vue'),
          meta: { title: '语音中心', titleKey: 'nav.speech' }
        },
        {
          path: 'playground',
          name: 'playground',
          component: () => import('@/views/playground/ModelServicesView.vue'),
          meta: { title: '模型体验', titleKey: 'nav.playground' }
        },
        {
          path: 'playground/chat/:id',
          name: 'playgroundChat',
          component: () => import('@/views/playground/ModelServiceChatView.vue'),
          meta: { title: '模型对话', titleKey: 'nav.playground' }
        },
        {
          path: 'playground/service/:serviceId',
          name: 'playgroundService',
          component: () => import('@/views/playground/ModelServiceDetailView.vue'),
          meta: { title: '服务详情', titleKey: 'nav.playground' }
        },
        {
          path: 'playground/debug/:serviceId',
          name: 'playgroundDebug',
          component: () => import('@/views/playground/ModelServiceDebugView.vue'),
          meta: { title: 'API 调试', titleKey: 'nav.playground' }
        },
        {
          path: 'playground/media-gen/:serviceId',
          name: 'playgroundMediaGen',
          component: () => import('@/views/imagegen/ImageGenView.vue'),
          props: (route) => ({ serviceId: String(route.params.serviceId) }),
          meta: { title: '图像生成', titleKey: 'nav.playground' }
        },
        {
          path: 'playground/speech/:serviceId',
          name: 'playgroundSpeech',
          component: () => import('@/views/playground/SpeechClientView.vue'),
          meta: { title: '语音应用', titleKey: 'nav.playground' }
        },
        {
          path: 'inference',
          name: 'inference',
          component: () => import('@/views/inference/InferenceView.vue'),
          meta: { title: '推理服务', titleKey: 'nav.inference' }
        },
        {
          path: 'inference/canary',
          name: 'inferenceRoutes',
          component: () => import('@/views/inference/InferenceRoutesView.vue'),
          meta: { title: 'Canary 灰度发布', titleKey: 'nav.inference' }
        },
        {
          path: 'inference/canary/:id',
          name: 'inferenceRouteDetail',
          component: () => import('@/views/inference/InferenceRouteDetailView.vue'),
          meta: { title: '灰度路由详情', titleKey: 'nav.inference' }
        },
        {
          path: 'inference/openai',
          name: 'inferenceOpenAi',
          component: () => import('@/views/inference/InferenceOpenAiView.vue'),
          meta: { title: 'OpenAI 兼容接入', titleKey: 'inferenceOpenAi.title' }
        },
        {
          path: 'inference/:id',
          name: 'inferenceDetail',
          component: () => import('@/views/inference/InferenceDetailView.vue'),
          meta: { title: '推理实例详情', titleKey: 'nav.inference' }
        },
        {
          path: 'inference/:id/chat',
          name: 'inferenceChat',
          redirect: (to) => ({ name: 'inferenceDetail', params: { id: to.params.id }, query: { chat: String(to.params.id) } })
        },
        {
          path: 'eval',
          name: 'eval',
          component: () => import('@/views/eval/EvalView.vue'),
          meta: { title: '模型评测', titleKey: 'nav.eval', queryKey: true }
        },
        {
          path: 'eval/:id',
          name: 'evalDetail',
          component: () => import('@/views/eval/EvalDetailView.vue'),
          meta: { title: '评测详情', titleKey: 'nav.eval' }
        },
        {
          path: 'compress',
          name: 'compress',
          component: () => import('@/views/compress/CompressView.vue'),
          meta: { title: '模型压缩', titleKey: 'nav.compress' }
        },
        {
          path: 'compress/plans',
          name: 'compressPlans',
          component: () => import('@/views/compress/CompressionPlansView.vue'),
          meta: { title: '压缩方案', titleKey: 'nav.compress' }
        },
        {
          path: 'compress/templates',
          name: 'compressPlanTemplates',
          component: () => import('@/views/compress/CompressionPlanTemplatesView.vue'),
          meta: { title: '方案模板', titleKey: 'nav.compress' }
        },
        {
          path: 'compress/plans/new',
          name: 'compressPlanNew',
          component: () => import('@/views/compress/CompressionPlanWizardView.vue'),
          meta: { title: '创建压缩方案', titleKey: 'nav.compress' }
        },
        {
          path: 'compress/plans/canvas',
          name: 'compressPlanCanvas',
          component: () => import('@/views/compress/CompressionPlanCanvasView.vue'),
          meta: { title: '自由画布压缩方案', titleKey: 'nav.compress' }
        },
        {
          path: 'compress/plans/:id/edit',
          name: 'compressPlanEdit',
          component: () => import('@/views/compress/CompressionPlanCanvasView.vue'),
          meta: { title: '编辑压缩方案', titleKey: 'nav.compress' }
        },
        {
          path: 'compress/plans/:id',
          name: 'compressPlan',
          component: () => import('@/views/compress/CompressionPlanView.vue'),
          meta: { title: '压缩方案', titleKey: 'nav.compress' }
        },
        {
          path: 'compress/quality',
          name: 'compressQuality',
          component: () => import('@/views/compress/CompressQualityView.vue'),
          meta: { title: '压缩质量中心', titleKey: 'nav.compress', queryKey: true }
        },
        {
          path: 'compress/:id',
          name: 'compressDetail',
          component: () => import('@/views/compress/CompressDetailView.vue'),
          meta: { title: '压缩任务详情', titleKey: 'nav.compress' }
        },
        {
          path: 'engines/jobs/:id',
          name: 'engineJobDetail',
          component: () => import('@/views/engines/EngineJobView.vue'),
          meta: { title: '引擎作业详情', titleKey: 'page.engineJob' }
        },
        {
          path: 'nodes',
          name: 'nodes',
          component: () => import('@/views/NodesView.vue'),
          meta: { title: '计算节点', titleKey: 'page.nodes', queryKey: true }
        },
        {
          path: 'nodes/:nodeId',
          name: 'nodeDetail',
          component: () => import('@/views/NodeDetailView.vue'),
          meta: { title: '节点详情', titleKey: 'page.nodes' }
        },
        {
          path: 'components',
          name: 'components',
          component: () => import('@/views/ComponentsView.vue'),
          meta: { title: '运行组件', titleKey: 'page.components', queryKey: true }
        },
        {
          path: 'components/:componentId',
          name: 'componentDetail',
          component: () => import('@/views/ComponentDetailView.vue'),
          meta: { title: '组件详情', titleKey: 'page.components' }
        },
        {
          path: 'images',
          name: 'images',
          component: () => import('@/views/images/ImagesView.vue'),
          meta: { title: '容器镜像', titleKey: 'page.images', queryKey: true }
        },
        {
          path: 'images/base-images/:id',
          name: 'imageBaseDetail',
          component: () => import('@/views/images/BaseImageDetailView.vue'),
          meta: { title: '基础镜像详情', titleKey: 'page.images' }
        },
        {
          path: 'images/specs/:id',
          name: 'imageSpecDetail',
          component: () => import('@/views/images/SpecDetailView.vue'),
          meta: { title: '镜像规约详情', titleKey: 'page.images' }
        },
        {
          path: 'images/builds/:id',
          name: 'imageBuildDetail',
          component: () => import('@/views/images/BuildDetailView.vue'),
          meta: { title: '构建详情', titleKey: 'page.images' }
        },
        {
          path: 'images/artifacts/:id',
          name: 'imageArtifactDetail',
          component: () => import('@/views/images/ArtifactDetailView.vue'),
          meta: { title: '产物详情', titleKey: 'page.images' }
        },
        {
          path: 'gpu',
          name: 'gpuCluster',
          component: () => import('@/views/gpu/GpuGovernanceView.vue'),
          meta: { title: 'GPU 治理', titleKey: 'nav.gpuGovernance' }
        },
        {
          path: 'gpu/allocations',
          name: 'gpuAllocations',
          redirect: (to) => ({ path: '/gpu', query: { ...to.query, section: 'leases' } })
        },
        {
          path: 'gpu/events',
          name: 'gpuEvents',
          redirect: (to) => ({ path: '/gpu', query: { ...to.query, section: 'events' } })
        },
        {
          path: 'settings',
          name: 'settings',
          component: () => import('@/views/SettingsView.vue'),
          meta: { title: '设置', titleKey: 'page.settings' }
        },
        {
          path: 'settings/storage',
          name: 'storageGovernance',
          component: () => import('@/views/StorageGovernanceView.vue'),
          meta: { title: '存储治理', titleKey: 'page.storageGovernance' }
        },
        {
          path: 'admin',
          component: () => import('@/layouts/AdminLayout.vue'),
          redirect: { name: 'adminOverview' },
          children: [
            {
              path: '',
              name: 'adminOverview',
              component: () => import('@/views/admin/AdminOverviewView.vue'),
              meta: { title: '概览', titleKey: 'admin.nav.overview' }
            },
            {
              path: 'tenants',
              name: 'adminTenants',
              component: () => import('@/views/admin/AdminTenantsView.vue'),
              meta: { title: '租户管理', titleKey: 'admin.nav.tenants' }
            },
            {
              path: 'users',
              name: 'adminUsers',
              component: () => import('@/views/admin/AdminUsersView.vue'),
              meta: { title: '用户管理', titleKey: 'admin.nav.users' }
            },
            {
              path: 'roles',
              name: 'adminRoles',
              component: () => import('@/views/admin/AdminRolesView.vue'),
              meta: { title: '角色管理', titleKey: 'admin.nav.roles' }
            },
            {
              path: 'assistant',
              name: 'adminAssistant',
              component: () => import('@/views/admin/AdminAssistantView.vue'),
              meta: { title: '智伴模型', titleKey: 'admin.nav.assistant' }
            },
            {
              path: 'policies',
              name: 'adminPolicies',
              component: () => import('@/views/admin/AdminPoliciesView.vue'),
              meta: { title: 'GPU 策略', titleKey: 'admin.nav.policies' }
            },
            {
              path: 'usage',
              name: 'adminUsage',
              component: () => import('@/views/admin/AdminUsageView.vue'),
              meta: { title: '计量与配额', titleKey: 'admin.nav.usage' }
            },
            {
              path: 'audit',
              name: 'adminAudit',
              component: () => import('@/views/admin/AdminAuditView.vue'),
              meta: { title: '审计日志', titleKey: 'admin.nav.audit' }
            },
            {
              path: 'model-audit',
              name: 'adminModelAudit',
              component: () => import('@/views/admin/AdminModelAuditView.vue'),
              meta: { title: '体验审计', titleKey: 'admin.nav.modelAudit' }
            }
          ]
        }
      ]
    },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ]
})

router.beforeEach((to) => {
  const token = getToken()
  // 未登录访问受保护页面 → 跳登录页并记录来源
  if (!token && to.meta.public !== true) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  // 已登录访问登录页 → 回首页
  if (token && to.path === '/login') {
    return { path: '/' }
  }
  const title = (to.meta.title as string) || ''
  const titleKey = (to.meta.titleKey as string) || ''
  document.title = `${titleKey ? tt(titleKey, title) : title} - AI-MaaS`
  return true
})

export default router
