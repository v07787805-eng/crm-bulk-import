import { axiosClient } from './axiosClient';
import type {
  CreateMappingRequest,
  MappingResponse,
  UpdateMappingRequest,
} from '../types/api';

export const mappingApi = {
  async getAllMappings(): Promise<MappingResponse[]> {
    const { data } = await axiosClient.get<MappingResponse[]>('/api/mappings');
    return data;
  },

  async getMapping(id: number): Promise<MappingResponse> {
    const { data } = await axiosClient.get<MappingResponse>(`/api/mappings/${id}`);
    return data;
  },

  async createMapping(payload: CreateMappingRequest): Promise<MappingResponse> {
    const { data } = await axiosClient.post<MappingResponse>('/api/mappings', payload);
    return data;
  },

  async updateMapping(
    id: number,
    payload: UpdateMappingRequest
  ): Promise<MappingResponse> {
    const { data } = await axiosClient.put<MappingResponse>(
      `/api/mappings/${id}`,
      payload
    );
    return data;
  },

  async deleteMapping(id: number): Promise<void> {
    await axiosClient.delete(`/api/mappings/${id}`);
  },
};
