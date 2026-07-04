const prisma = require("../../config/database");

const findAll = () => {
  return prisma.user.findMany({
    select: {
      id: true,
      email: true,
      name: true,
      role: true,
      phone: true,
      googleId: true,
      createdAt: true,
      updatedAt: true,
      _count: {
        select: {
          orders: true,
          addresses: true,
        },
      },
    },
    orderBy: { createdAt: "desc" },
  });
};

module.exports = { findAll };
