package com.jam2in.session.data.arcus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import java.util.HashMap;
import java.util.Map;

public class ArcusSessionSerializer {

	private static final Log logger = LogFactory.getLog(ArcusSessionSerializer.class);

	private static final String BYTE_CLASS_NAME = byte[].class.getName();

	private static final byte[] EMPTY_BYTE_ARRAY = new byte[0];

	private final ObjectMapper objectMapper;

	public ArcusSessionSerializer(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public Object fromJson(String target) {
		int i = target.indexOf("|");
		String typeString = target.substring(0, i);
		try {
			Class<?> aClass = Class.forName(typeString);
			Object o = objectMapper.readValue(target.substring(i + 1), aClass);
			if (o != null && aClass.equals(byte[].class) && ((byte[]) o).length == 0) {
				return null;
			}
			return o;
		} catch (ClassNotFoundException e) {
			throw new ArcusSystemException("cannot find class: " + typeString);
		} catch (JsonProcessingException e) {
			// FIXME: for now, do not throw exception when deserialize failed.
			logger.warn("Failed to deserialize: " + target, e);
			return null;
		}
	}

	public String toJson(Object target) {
		try {
			if (target != null) {
				return target.getClass().getName() + "|" + objectMapper.writeValueAsString(target);
			} else {
				return BYTE_CLASS_NAME + "|" + objectMapper.writeValueAsString(EMPTY_BYTE_ARRAY);
			}
		} catch (JsonProcessingException e) {
			throw new ArcusSystemException(e);
		}
	}

	public Map<String, Object> deserializeMap(Map<String, Object> serializedMap) {
		Map<String, Object> resultMap = new HashMap<>();
		if (serializedMap != null) {
			for (Map.Entry<String, Object> entry : serializedMap.entrySet()) {
				String key = entry.getKey();
				Object value = entry.getValue();
				if (value == null) {
					resultMap.put(key, null);
					continue;
				}
				resultMap.put(key, fromJson(value.toString()));
			}
		}
		return resultMap;
	}

	public Map<String, Object> serializeMap(Map<String, Object> map) {
		Map<String, Object> resultMap = new HashMap<>();
		if (map != null) {
			map.forEach((key, value) -> resultMap.put(key, toJson(value)));
		}
		return resultMap;
	}
}
