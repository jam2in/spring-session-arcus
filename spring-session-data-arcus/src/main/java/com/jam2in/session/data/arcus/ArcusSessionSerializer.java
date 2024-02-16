package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.Map;

public class ArcusSessionSerializer {
	private final ObjectMapper objectMapper;

	public ArcusSessionSerializer(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public Object fromJson(String target) throws JsonProcessingException, ClassNotFoundException {
		int i = target.indexOf("|");
		String typeString = target.substring(0, i);
		Class<?> aClass = Class.forName(typeString);
		try {
			return objectMapper.readValue(target.substring(i + 1), aClass);
		} catch (Exception e) {
			throw new IllegalStateException("Cannot deserialize value from JSON String.", e);
		}
	}

	public String toJson(Object target) throws JsonProcessingException {
		if (target != null) {
			return target.getClass().getName() + "|" + objectMapper.writeValueAsString(target);
		} else {
			return null;
		}
	}

	public Map<String, Object> deserializeMap(Map<String, Object> serializedMap) {
		Map<String, Object> resultMap = new HashMap<>();
		if (serializedMap != null) {
			for(Map.Entry<String, Object> entry : serializedMap.entrySet()) {
				String key = entry.getKey();
				Object value = entry.getValue();
				try {
					if(value == null) {
						resultMap.put(key, null);
						continue;
					}
					resultMap.put(key, fromJson(value.toString()));
				} catch (JsonProcessingException | ClassNotFoundException e) {
					throw new RuntimeException(e);
				}
			}
		}
		return resultMap;
	}

	public Map<String, Object> serializeMap(Map<String, Object> map) {
		Map<String, Object> resultMap = new HashMap<>();
		if (map != null) {
			map.forEach((key, value) -> {
				try {
					resultMap.put(key, toJson(value));
				} catch (JsonProcessingException e) {
					throw new RuntimeException(e);
				}
			});
		}
		return resultMap;
	}
}
