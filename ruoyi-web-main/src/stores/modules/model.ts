import type { GetSessionListVO } from '@/api/model/types';
import { defineStore } from 'pinia';
import { getModelList } from '@/api';
import { useUserStore } from './user';

// 模型管理
export const useModelStore = defineStore('model', () => {
  // 当前模型
  const currentModelInfo = ref<GetSessionListVO>({});

  // 设置当前模型
  const setCurrentModelInfo = (modelInfo: GetSessionListVO) => {
    currentModelInfo.value = modelInfo;
  };

  // 模型菜单列表
  const modelList = ref<GetSessionListVO[]>([]);
  let loadingPromise: Promise<void> | undefined;
  // 请求模型菜单列表
  const requestModelList = async (preferBackendDefault = false) => {
    // 没有 token 时不请求
    const userStore = useUserStore();
    if (!userStore.token) {
      modelList.value = [];
      currentModelInfo.value = {};
      return;
    }

    // 多个聊天组件同时初始化时复用同一次请求，避免重复拉取。
    if (loadingPromise)
      return loadingPromise;

    loadingPromise = (async () => {
      try {
        const res = await getModelList({ category: 'chat' });
        // 后端仅返回可展示模型；前端再过滤一次，兼容旧版本后端或缓存响应。
        modelList.value = (res.data || []).filter(
          (model: GetSessionListVO) => model.category === 'chat' && model.modelShow !== 'N',
        );

        const selectedModelName = currentModelInfo.value?.modelName;
        const latestSelection = modelList.value.find(
          (model: GetSessionListVO) => model.modelName === selectedModelName,
        );
        if (!preferBackendDefault && latestSelection) {
          // 使用后台返回的新对象，确保地址、供应商、描述等配置同步更新。
          currentModelInfo.value = latestSelection;
        }
        else {
          // 后端会将默认模型排在首位；旧选择失效时也自动切到首个可用模型。
          currentModelInfo.value = modelList.value[0] || {};
        }
      }
      catch (error) {
        console.error('requestModelList错误', error);
      }
      finally {
        loadingPromise = undefined;
      }
    })();

    return loadingPromise;
  };

  return {
    currentModelInfo,
    setCurrentModelInfo,
    modelList,
    requestModelList,
  };
});
