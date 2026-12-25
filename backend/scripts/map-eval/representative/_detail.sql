SELECT r.x, r.y, r.rn, p.public_id, p.name, p.address, p.category,
       ST_X(p.location::geometry) AS lng, ST_Y(p.location::geometry) AS lat
  FROM picked r JOIN places p ON p.id = r.id
 ORDER BY r.x, r.y, r.rn
