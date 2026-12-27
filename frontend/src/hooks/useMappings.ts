import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { mappingApi } from '../api/mappingApi';
import type { CreateMappingRequest, UpdateMappingRequest } from '../types/api';

export const mappingKeys = {
  all: ['mappings'] as const,
  detail: (id: number) => [...mappingKeys.all, 'detail', id] as const,
};

export function useMappingsQuery() {
  return useQuery({
    queryKey: mappingKeys.all,
    queryFn: () => mappingApi.getAllMappings(),
  });
}

export function useCreateMappingMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: CreateMappingRequest) => mappingApi.createMapping(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: mappingKeys.all });
    },
  });
}

export function useUpdateMappingMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, payload }: { id: number; payload: UpdateMappingRequest }) =>
      mappingApi.updateMapping(id, payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: mappingKeys.all });
    },
  });
}

export function useDeleteMappingMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: number) => mappingApi.deleteMapping(id),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: mappingKeys.all });
    },
  });
}
